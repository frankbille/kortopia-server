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
class Sessions(private val db: Database, private val clock: Clock, private val membership: Membership, settings: Settings) {
    private val jdbc = db.jdbc
    private val lifetime = Duration.ofDays(settings.sessionDays).toMillis()

    /**
     * Null if the [user] got another password, was disabled or was deleted since they were looked up: checking a password takes a while,
     * and a session must not begin after an administrator has ended them all. Whoever comes last waits for the other at the update.
     *
     * Refused when it is too long since the provider said that they may use the app, see [Membership].
     */
    fun begin(user: User, device: String): NewKey? {
        val key = Keys.new(Keys.SESSION)
        val now = clock.millis()
        val until = membership.until(user.id)
        if (until != null && until <= now) throw ApiException(HttpStatus.FORBIDDEN, "use_provider", "Sign in with the provider instead of the password")
        val same = db.write {
            val rows = jdbc.update(
                "UPDATE app_user SET disabled = disabled WHERE id = ? AND disabled = ? AND COALESCE(password_hash, '') = ?",
                user.id, false, user.passwordHash.orEmpty(),
            )
            if (rows == 0) return@write false
            jdbc.update(
                "INSERT INTO session (id, user_id, key_hash, device, signed_in_at, last_used_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), user.id, Keys.hash(key), device, now, now, now + lifetime,
            )
            jdbc.update(
                "DELETE FROM session WHERE user_id = ? AND id NOT IN (SELECT id FROM session WHERE user_id = ? ORDER BY last_used_at DESC, id LIMIT $MOST)",
                user.id, user.id,
            )
            true
        }
        return if (same) NewKey(key, earliest(now + lifetime, until)) else null
    }

    fun find(key: String): SignedIn? {
        val hash = Keys.hash(key)
        val now = clock.millis()
        class Found(val who: SignedIn, val lastUsedAt: Long, val renewed: Boolean)
        val found = jdbc.query(
            """SELECT s.id, s.user_id, s.signed_in_at, s.last_used_at, s.key_hash, u.administrator FROM session s JOIN app_user u ON u.id = s.user_id
               WHERE (s.key_hash = ? OR s.next_hash = ?) AND s.expires_at > ? AND u.disabled = ? AND ${membership.condition}""",
            { rs, _ ->
                Found(
                    SignedIn(rs.getString("user_id"), rs.getString("id"), rs.getBoolean("administrator"), rs.getLong("signed_in_at")),
                    rs.getLong("last_used_at"), rs.getString("key_hash") != hash,
                )
            },
            hash, hash, now, false, *membership.arguments(),
        ).firstOrNull() ?: return null
        // The phone has the new key and uses it: the old one is over.
        if (found.renewed) jdbc.update("UPDATE session SET key_hash = next_hash, next_hash = NULL WHERE next_hash = ?", hash)
        if (now - found.lastUsedAt > HOUR) jdbc.update("UPDATE session SET last_used_at = ? WHERE id = ?", now, found.who.sessionId)
        return found.who
    }

    /** The old key goes on working until the new one is used, in case the answer never arrives. */
    fun renew(who: SignedIn): NewKey {
        val key = Keys.new(Keys.SESSION)
        val expires = clock.millis() + lifetime
        val renewed = jdbc.update("UPDATE session SET next_hash = ?, expires_at = ? WHERE id = ?", Keys.hash(key), expires, who.sessionId)
        if (renewed == 0) throw ApiException(HttpStatus.UNAUTHORIZED, "not_signed_in", "Sign in first")
        return NewKey(key, earliest(expires, membership.until(who.userId)))
    }

    fun of(user: String, current: String): List<SessionInfo> = membership.until(user).let { until -> jdbc.query(
        "SELECT id, device, signed_in_at, last_used_at, expires_at FROM session WHERE user_id = ? AND expires_at > ? ORDER BY last_used_at DESC, id",
        { rs, _ -> SessionInfo(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4), earliest(rs.getLong(5), until), rs.getString(1) == current) },
        user, clock.millis(),
    ) }

    private fun earliest(expires: Long, until: Long?) = if (until == null) expires else minOf(expires, until)

    /** The user is part of the question, so that nobody can end another one's session. */
    fun end(user: String, session: String): Boolean = jdbc.update("DELETE FROM session WHERE id = ? AND user_id = ?", session, user) > 0

    /** Also a new key for this session that isn't used yet: somebody else with a copy of the old key can have asked for it. */
    fun endOthers(user: String, except: String) = db.write {
        jdbc.update("DELETE FROM session WHERE user_id = ? AND id <> ?", user, except)
        jdbc.update("UPDATE session SET next_hash = NULL WHERE id = ?", except)
        Unit
    }

    fun forgetExpired() {
        jdbc.update("DELETE FROM session WHERE expires_at <= ?", clock.millis())
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val MOST = 50
    }
}
