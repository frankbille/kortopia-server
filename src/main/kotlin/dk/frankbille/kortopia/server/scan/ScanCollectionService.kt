package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.exceptions.ErrorCode.SCANS_DELETED
import dk.frankbille.kortopia.server.exceptions.ErrorCode.SCANS_OFF
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.NotSignedInException
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionOperations

/** Until the user has deleted any. */
private const val FIRST_COLLECTION = 1L

/** All the scans of a user: how many there are, deleting them, and one writer at a time. */
@Service
class ScanCollectionService(
    private val scanCollectionRepository: ScanCollectionRepository,
    private val scanRepository: ScanRepository,
    private val scanReplayRepository: ScanReplayRepository,
    private val transaction: TransactionOperations,
    private val properties: KortopiaProperties,
) {

    fun findMyScans(userId: String): MyScans =
        MyScans(
            isReceiving = properties.scanResults,
            collection = scanCollectionRepository.findNumber(userId) ?: FIRST_COLLECTION,
            count = count(userId),
            keptDays = properties.scanDays,
            mostScans = properties.scansPerUser,
        )

    fun count(userId: String) = ScanCount(scanRepository.countOfUser(userId), scanReplayRepository.countOfUser(userId))

    /** What is on its way is for the collection before, and is refused when it arrives. */
    @Transactional
    fun deleteScans(userId: String): MyScans {
        lock(userId)
        scanRepository.deleteOfUser(userId)
        scanCollectionRepository.beginNext(userId)
        return findMyScans(userId)
    }

    fun requireReceiving() {
        if (!properties.scanResults) {
            throw ScansOffException()
        }
    }

    /**
     * Does [work] while nobody else writes the user's scans, and only when [collection] is the one they have now. Nothing
     * may be loaded before this is called.
     */
    fun <T : Any> write(
        userId: String,
        collection: Long,
        work: () -> T,
    ): T =
        write(userId) {
            if (scanCollectionRepository.findNumber(userId) != collection) {
                throw ScansDeletedException()
            }
            work()
        }

    fun <T : Any> write(
        userId: String,
        work: () -> T,
    ): T =
        transaction.execute {
            lock(userId)
            work()
        }

    /** The user can have been deleted while the request was on its way. */
    private fun lock(userId: String) {
        try {
            scanCollectionRepository.lock(userId)
        } catch (_: DataIntegrityViolationException) {
            throw NotSignedInException()
        }
    }
}

class ScansOffException : ErrorCodeException("This server takes no scans", SCANS_OFF, HttpStatus.FORBIDDEN)

class ScansDeletedException :
    ErrorCodeException("The user has deleted their scans since", SCANS_DELETED, HttpStatus.CONFLICT)
