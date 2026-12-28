package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.Settings
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.web.ApiException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.UUID

/** Who is asking. What a controller gets with `@AuthenticationPrincipal`. */
data class SignedIn(val userId: String, val sessionId: String, val administrator: Boolean, val signedInAt: Long)

data class NewKey(val key: String, val expiresAt: Long)

data class SessionInfo(val id: String, val device: String, val signedInAt: Long, val lastUsedAt: Long, val expiresAt: Long, val current: Boolean)

@Component
class Sessions(private val db: Database, private val clock: Clock, settings: Settings) {
    private val jdbc = db.jdbc
    private val lifetime = Duration.ofDays(settings.sessionDays).toMillis()

    fun begin(user: String, device: String): NewKey {
        val key = Keys.new(Keys.SESSION)
        val now = clock.millis()
        db.write {
            jdbc.update(
                "INSERT INTO session (id, user_id, key_hash, device, signed_in_at, last_used_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), user, Keys.hash(key), device, now, now, now + lifetime,
            )
            jdbc.update(
                "DELETE FROM session WHERE user_id = ? AND id NOT IN (SELECT id FROM session WHERE user_id = ? ORDER BY last_used_at DESC, id LIMIT $MOST)",
                user, user,
            )
        }
        return NewKey(key, now + lifetime)
    }

    fun find(key: String): SignedIn? {
        val hash = Keys.hash(key)
        val now = clock.millis()
        class Found(val who: SignedIn, val lastUsedAt: Long, val renewed: Boolean)
        val found = jdbc.query(
            """SELECT s.id, s.user_id, s.signed_in_at, s.last_used_at, s.key_hash, u.administrator FROM session s JOIN app_user u ON u.id = s.user_id
               WHERE (s.key_hash = ? OR s.next_hash = ?) AND s.expires_at > ? AND u.disabled = ?""",
            { rs, _ ->
                Found(
                    SignedIn(rs.getString("user_id"), rs.getString("id"), rs.getBoolean("administrator"), rs.getLong("signed_in_at")),
                    rs.getLong("last_used_at"), rs.getString("key_hash") != hash,
                )
            },
            hash, hash, now, false,
        ).firstOrNull() ?: return null
        // The phone has the new key and uses it: the old one is over.
        if (found.renewed) jdbc.update("UPDATE session SET key_hash = next_hash, next_hash = NULL WHERE next_hash = ?", hash)
        if (now - found.lastUsedAt > HOUR) jdbc.update("UPDATE session SET last_used_at = ? WHERE id = ?", now, found.who.sessionId)
        return found.who
    }

    /** The old key goes on working until the new one is used, in case the answer never arrives. */
    fun renew(session: String): NewKey {
        val key = Keys.new(Keys.SESSION)
        val expires = clock.millis() + lifetime
        val renewed = jdbc.update("UPDATE session SET next_hash = ?, expires_at = ? WHERE id = ?", Keys.hash(key), expires, session)
        if (renewed == 0) throw ApiException(HttpStatus.UNAUTHORIZED, "not_signed_in", "Sign in first")
        return NewKey(key, expires)
    }

    fun of(user: String, current: String): List<SessionInfo> = jdbc.query(
        "SELECT id, device, signed_in_at, last_used_at, expires_at FROM session WHERE user_id = ? AND expires_at > ? ORDER BY last_used_at DESC, id",
        { rs, _ -> SessionInfo(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getString(1) == current) },
        user, clock.millis(),
    )

    /** The user is part of the question, so that nobody can end another one's session. */
    fun end(user: String, session: String): Boolean = jdbc.update("DELETE FROM session WHERE id = ? AND user_id = ?", session, user) > 0

    fun endOthers(user: String, except: String) {
        jdbc.update("DELETE FROM session WHERE user_id = ? AND id <> ?", user, except)
    }

    fun forgetExpired() {
        jdbc.update("DELETE FROM session WHERE expires_at <= ?", clock.millis())
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val MOST = 50
    }
}
