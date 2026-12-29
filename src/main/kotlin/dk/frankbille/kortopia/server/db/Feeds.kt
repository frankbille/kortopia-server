package dk.frankbille.kortopia.server.db

import dk.frankbille.kortopia.server.web.ApiException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

/** The number of a change that is being written. */
class Change(private val next: Long) {
    var used = false
        private set

    /** For every row that is written. A delivery that changes nothing never asks for it, and then no phone hears of it. */
    val rev: Long
        get() {
            used = true
            return next
        }
}

/** The rows of cards or prices that changed, in order. See `feed` in the first migration. */
@Component
class Feeds(private val db: Database) {
    /** One writer at a time for each feed. */
    fun <T : Any> write(feed: String, work: (Change) -> T): T = db.write {
        val last = db.jdbc.queryForObject<Long>("UPDATE feed SET rev = rev WHERE name = ? RETURNING rev", feed)!!
        val change = Change(last + 1)
        val result = work(change)
        if (change.used) db.jdbc.update("UPDATE feed SET rev = ? WHERE name = ?", last + 1, feed)
        result
    }

    /** The last change that can be read. Ask for this first, and then for nothing newer. */
    fun head(feed: String): Long = db.jdbc.queryForObject<Long>("SELECT rev FROM feed WHERE name = ?", feed)!!
}

/** How far somebody has read: everything before the change [rev], and of that change everything up to [key]. */
data class Position(val rev: Long, val key: String) {
    companion object {
        val START = Position(0, "")

        /** Everything up to and with the change [head] has been read. */
        fun after(head: Long) = Position(head + 1, "")
    }
}

/**
 * Turns a position into the text the app keeps, and back. [scope] is what was asked for, such as the languages: a cursor is only good for the same.
 * It holds nothing secret and isn't signed. All it can do is choose where to begin in something the caller may read.
 */
@Component
class Cursors(private val db: Database) {
    @Volatile
    private var epoch: String? = null

    fun write(scope: String, position: Position): String =
        encoder.encodeToString("${epoch()}.${digest(scope)}.${position.rev}.${position.key}".toByteArray())

    /** @param head the newest there is: a cursor from after that comes from a time that has been undone. */
    fun read(scope: String, cursor: String?, head: Long): Position {
        if (cursor.isNullOrEmpty()) return Position.START
        val parts = runCatching { String(Base64.getUrlDecoder().decode(cursor)).split('.', limit = 4) }.getOrNull()
        val rev = parts?.getOrNull(2)?.toLongOrNull()
        if (parts == null || parts.size != 4 || rev == null || rev < 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "invalid", "The cursor isn't one from this server")
        }
        if (parts[0] != epoch() || parts[1] != digest(scope) || rev > head + 1) {
            throw ApiException(HttpStatus.GONE, "cursor_expired", "Begin again without a cursor")
        }
        return Position(rev, parts[3])
    }

    /** @param also what has to be saved together with it */
    fun expireAll(also: () -> Unit = {}) {
        val new = newEpoch()
        db.write {
            db.jdbc.update("INSERT INTO server_state (id, epoch) VALUES (1, ?) ON CONFLICT (id) DO UPDATE SET epoch = excluded.epoch", new)
            also()
        }
        // Only now, and not while somebody reads the old one.
        synchronized(this) { epoch = new }
    }

    /** Takes the one row that every server has, and keeps it until the transaction is over: for what only one may do at a time. */
    fun oneAtATime() {
        db.jdbc.update("INSERT INTO server_state (id, epoch) VALUES (1, ?) ON CONFLICT (id) DO UPDATE SET epoch = server_state.epoch", newEpoch())
    }

    private fun epoch(): String = epoch ?: synchronized(this) {
        db.jdbc.update("INSERT INTO server_state (id, epoch) VALUES (1, ?) ON CONFLICT (id) DO NOTHING", newEpoch())
        db.jdbc.queryForObject<String>("SELECT epoch FROM server_state")!!.also { epoch = it }
    }

    private fun newEpoch() = UUID.randomUUID().toString().take(8)

    private fun digest(scope: String): String =
        encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(scope.toByteArray()).copyOf(6))

    private companion object {
        val encoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()
    }
}
