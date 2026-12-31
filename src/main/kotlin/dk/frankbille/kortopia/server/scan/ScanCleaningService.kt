package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val SECONDS_TO_STOP = 10L

/** So few at a time that somebody who sends scans meanwhile hardly waits. */
private const val DELETED_AT_ONCE = 500

/**
 * Deletes scans that are too old, or more than a user may have, the oldest first. It has a thread of its own, so nobody waits
 * for all of it, however many there are.
 */
@Service
class ScanCleaningService(
    private val scanCollectionRepository: ScanCollectionRepository,
    private val scanCollectionService: ScanCollectionService,
    private val scanRepository: ScanRepository,
    private val scanReplayRepository: ScanReplayRepository,
    private val properties: KortopiaProperties,
    private val clock: Clock,
) {

    private val worker =
        Executors.newSingleThreadExecutor(
            Thread
                .ofPlatform()
                .name("scans")
                .daemon()
                .factory(),
        )
    private val isWaiting = AtomicBoolean()

    @PreDestroy
    fun stop() {
        worker.shutdown()
        worker.awaitTermination(SECONDS_TO_STOP, TimeUnit.SECONDS)
    }

    fun wakeIfTooMany(count: ScanCount) {
        if (count.scans > properties.scansPerUser || count.replays > properties.scansPerUser) {
            wake()
        }
    }

    /** Once an hour, and when somebody has sent too many. */
    fun wake() {
        if (!worker.isShutdown && isWaiting.compareAndSet(false, true)) {
            worker.execute {
                isWaiting.set(false)
                clean()
            }
        }
    }

    private fun clean() {
        try {
            val before = clock.millis() - Duration.ofDays(properties.scanDays).toMillis()
            for (userId in scanCollectionRepository.findUserIds()) {
                while (!worker.isShutdown && deleteSome(userId, before) > 0) {
                    // Others get their turn between them.
                }
            }
        } catch (exception: Exception) {
            log.error("Old scans couldn't be deleted. It is tried again within an hour", exception)
        }
    }

    /** How many it was. */
    private fun deleteSome(
        userId: String,
        before: Long,
    ): Int {
        val isAnyLeft =
            scanRepository.findScannedBefore(userId, before, 1).isNotEmpty() ||
                scanCollectionService.count(userId).let {
                    it.scans > properties.scansPerUser || it.replays > properties.scansPerUser
                }
        // Most of the time there is nothing to do, and then nobody has to wait for this.
        return if (isAnyLeft) scanCollectionService.write(userId) { deleteOldest(userId, before) } else 0
    }

    private fun deleteOldest(
        userId: String,
        before: Long,
    ): Int {
        val tooMany =
            (
                scanRepository.countOfUser(
                    userId,
                ) - properties.scansPerUser
            ).coerceIn(0, DELETED_AT_ONCE.toLong())
        val scanIds =
            (
                scanRepository.findScannedBefore(userId, before, DELETED_AT_ONCE) +
                    scanRepository.findOldest(userId, tooMany.toInt())
            ).distinct()
        if (scanIds.isNotEmpty()) {
            scanRepository.deleteScans(userId, scanIds.toTypedArray())
        }
        val tooManyReplays =
            (scanReplayRepository.countOfUser(userId) - properties.scansPerUser).coerceIn(0, DELETED_AT_ONCE.toLong())
        val replays =
            if (tooManyReplays >
                0
            ) {
                scanReplayRepository.findOldest(userId, Limit.of(tooManyReplays.toInt()))
            } else {
                emptyList()
            }
        scanReplayRepository.deleteAllInBatch(replays)
        return scanIds.size + replays.size
    }

    private companion object {

        val log = LoggerFactory.getLogger(ScanCleaningService::class.java)!!
    }
}
