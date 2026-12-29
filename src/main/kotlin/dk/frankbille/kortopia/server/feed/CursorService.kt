package dk.frankbille.kortopia.server.feed

import dk.frankbille.kortopia.server.exceptions.ErrorCode.CURSOR_EXPIRED
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.serverstate.ServerStateService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.security.MessageDigest
import java.util.Base64

private const val PARTS_OF_A_CURSOR = 4
private const val BYTES_OF_A_SCOPE = 6

/**
 * Turns a position into the text the app keeps, and back. The scope is what was asked for, such as the languages: a
 * cursor is only good for the same.
 *
 * It holds nothing secret and isn't signed. All it can do is choose where to begin in something the caller may read.
 */
@Service
class CursorService(
    private val serverStateService: ServerStateService,
) {

    @Volatile
    private var epoch: String? = null

    fun write(
        scope: String,
        position: Position,
    ): String {
        val text = "${getEpoch()}.${checksumOf(scope)}.${position.revision}.${position.key}"
        return ENCODER.encodeToString(text.toByteArray())
    }

    /** @param lastRevision the newest there is: a cursor from after that comes from a time that has been undone */
    fun read(
        scope: String,
        cursor: String?,
        lastRevision: Long,
    ): Position {
        if (cursor.isNullOrEmpty()) {
            return Position.START
        }
        val parts =
            runCatching { String(Base64.getUrlDecoder().decode(cursor)).split('.', limit = PARTS_OF_A_CURSOR) }
                .getOrNull()
                ?.takeIf { it.size == PARTS_OF_A_CURSOR }
                ?: throw UnknownCursorException()
        val (epochOfCursor, checksumOfScope, revisionText, key) = parts
        val revision =
            revisionText
                .toLongOrNull()
                ?.takeIf { it >= 0 }
                ?: throw UnknownCursorException()
        if (epochOfCursor != getEpoch() || checksumOfScope != checksumOf(scope) || revision > lastRevision + 1) {
            throw CursorExpiredException()
        }
        return Position(revision, key)
    }

    /** Every app gets everything again. Needed after a backup has been put back. */
    @Transactional(propagation = MANDATORY)
    fun expireCursors() {
        val newEpoch = serverStateService.changeEpoch()
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {

                /** Only now, and not while somebody reads the old one. */
                override fun afterCommit() = synchronized(this@CursorService) { epoch = newEpoch }
            },
        )
    }

    private fun getEpoch(): String =
        epoch
            ?: synchronized(this) {
                serverStateService
                    .getEpoch()
                    .also { epoch = it }
            }

    private fun checksumOf(scope: String): String {
        val checksum = MessageDigest.getInstance("SHA-256").digest(scope.toByteArray())
        return ENCODER.encodeToString(checksum.copyOf(BYTES_OF_A_SCOPE))
    }

    private companion object {

        val ENCODER: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()
    }
}

class UnknownCursorException : InvalidInputException("The cursor isn't one from this server")

class CursorExpiredException : ErrorCodeException("Begin again without a cursor", CURSOR_EXPIRED, HttpStatus.GONE)
