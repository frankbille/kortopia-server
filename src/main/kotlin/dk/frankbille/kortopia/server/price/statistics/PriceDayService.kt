package dk.frankbille.kortopia.server.price.statistics

import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val CHECKS_IN_A_DAY = 24
private const val MOST_FAILURES = 2
private const val DAYS_WORTH_MENTIONING = 50
private const val SECONDS_TO_STOP = 10L
private val LONGEST_REST = Duration.ofSeconds(1)

/**
 * What there was of prices on each day: how many, what they add up to, and how they compare with the day before. Only
 * the backoffice uses it.
 *
 * It can't stay wrong: [check] finds days that nobody marked, and has each day worked out again about once a day,
 * whatever the reason was. So it is also right after a restore, or after an older version has been running.
 */
@Service
class PriceDayService(
    private val priceDayMarkService: PriceDayMarkService,
    private val priceDayWorkRepository: PriceDayWorkRepository,
    private val priceDayCalculationService: PriceDayCalculationService,
) {

    private val worker =
        Executors.newSingleThreadExecutor(
            Thread
                .ofPlatform()
                .name("price-days")
                .daemon()
                .factory(),
        )
    private val isWaiting = AtomicBoolean()

    @EventListener(ApplicationReadyEvent::class)
    fun start() {
        if (!worker.isShutdown) {
            worker.execute {
                try {
                    check()
                } catch (exception: Exception) {
                    // Tried again by HousekeepingService.
                    log.error("Couldn't see which days of prices to work out", exception)
                }
            }
        }
    }

    @PreDestroy
    fun stop() {
        worker.shutdown()
        worker.awaitTermination(SECONDS_TO_STOP, TimeUnit.SECONDS)
    }

    /** Finds the days nobody has marked, and takes the oldest results once more: all of them in [rounds] times. */
    fun check(rounds: Int = CHECKS_IN_A_DAY) {
        priceDayMarkService.markForgottenDays()
        priceDayMarkService.markOldestDays(rounds)
        wake()
    }

    /** Works out the days that are marked. Call it when the transaction is over. */
    fun wake() {
        if (!worker.isShutdown && isWaiting.compareAndSet(false, true)) {
            worker.execute {
                isWaiting.set(false)
                calculateMarkedDays()
            }
        }
    }

    /**
     * The first day first, so that the day before is always right. After each it rests for as long as it took, as the
     * app is more important.
     */
    private fun calculateMarkedDays() {
        val startedAt = System.nanoTime()
        val failedDays = HashSet<Int>()
        var finishedDays = 0
        while (!worker.isShutdown && failedDays.size <= MOST_FAILURES) {
            val dayStartedAt = System.nanoTime()
            val marks =
                try {
                    findNextDay(failedDays)
                } catch (exception: Exception) {
                    log.error("Couldn't see which days of prices to work out", exception)
                    return
                } ?: break
            try {
                priceDayCalculationService.calculate(marks)
                finishedDays++
            } catch (exception: Exception) {
                log.error("A day of prices couldn't be worked out. It is tried again within an hour", exception)
                failedDays += marks.day
            }
            Thread.sleep(minOf(timeSince(dayStartedAt), LONGEST_REST))
        }
        if (finishedDays > DAYS_WORTH_MENTIONING) {
            log.info("Worked out {} days of prices in {} seconds", finishedDays, timeSince(startedAt).toSeconds())
        }
    }

    private fun findNextDay(failedDays: Set<Int>): PriceDayMarks? =
        priceDayWorkRepository
            .findMarked(Limit.of(failedDays.size + 1))
            .firstOrNull { it.day !in failedDays }

    private fun timeSince(startedAt: Long): Duration = Duration.ofNanos(System.nanoTime() - startedAt)

    private companion object {

        val log = LoggerFactory.getLogger(PriceDayService::class.java)!!
    }
}
