package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.web.ApiException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.UUID

/** Who is asking. What a controller gets with `@AuthenticationPrincipal`. */
data class SignedIn(
    val userId: String, override val sessionId: String, val administrator: Boolean, val signedInAt: Long,
    /** From when the provider is to be asked again. Null if there is nothing to ask it with. */
    val askAt: Long? = null,
) : Acting

data class NewKey(val key: String, val expiresAt: Long)

data class SessionInfo(val id: String, val device: String, val signedInAt: Long, val lastUsedAt: Long, val expiresAt: Long, val current: Boolean)

@Component
class Sessions(private val db: Database, private val clock: Clock, private val membership: Membership, settings: KortopiaProperties) {
    private val jdbc = db.jdbc
    private val lifetime = Duration.ofDays(settings.sessionDays).toMillis()

    /**
     * Null if the [user] got another password, was disabled or was deleted since they were looked up: checking a password takes a while,
     * and a session must not begin after an administrator has ended them all. Whoever comes last waits for the other at the update.
     *
     * @param person who the provider said it is, just now. Without it, they came with a password. That isn't always enough, and neither is a provider without
     * a group when another one decides: see [Membership]
     */
    fun begin(user: User, device: String, person: Person? = null): NewKey? {
        val key = Keys.new(Keys.SESSION)
        val now = clock.millis()
        if ((person == null || !membership.decides(person.issuer)) && !membership.allowsOtherWays(user.id)) {
            throw ApiException(HttpStatus.FORBIDDEN, "use_provider", "Sign in with the provider that decides who may use this server")
        }
        val token = person?.refresh?.takeIf { membership.decides(person.issuer) }
        val id = UUID.randomUUID().toString()
        val same = db.write {
            val rows = jdbc.update(
                "UPDATE app_user SET disabled = disabled WHERE id = ? AND disabled = ? AND COALESCE(password_hash, '') = ?",
                user.id, false, user.passwordHash.orEmpty(),
            )
            if (rows == 0) return@write false
            jdbc.update(
                "INSERT INTO session (id, user_id, key_hash, device, signed_in_at, last_used_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                id, user.id, Keys.hash(key), device, now, now, now + lifetime,
            )
            active(user.id, now)
            if (person != null && !keep(id, user.id, key, person, token)) throw ApiException(HttpStatus.UNAUTHORIZED, "wrong_login", "Sign in again")
            jdbc.update(
                "DELETE FROM session WHERE user_id = ? AND id NOT IN (SELECT id FROM session WHERE user_id = ? ORDER BY last_used_at DESC, id LIMIT $MOST)",
                user.id, user.id,
            )
            true
        }
        return if (same) NewKey(key, earliest(now + lifetime, membership.until(user.id, if (token == null) null else now))) else null
    }

    /**
     * For a user who is signed in and has just added the [person]: from now on the provider can be asked about this session too.
     * False if it has a token already, or the provider doesn't decide anything. Then the new one isn't kept.
     */
    fun addToken(who: SignedIn, key: String, person: Person): Boolean = db.write {
        val token = person.refresh?.takeIf { membership.decides(person.issuer) }
        // A new key that was made and isn't used can't open the token, and the app has shown that it doesn't have it.
        val without = jdbc.update("UPDATE session SET next_hash = NULL WHERE id = ? AND key_hash = ? AND refresh_token IS NULL", who.sessionId, Keys.hash(key)) == 1
        without && keep(who.sessionId, who.userId, key, person, token) && token != null
    }

    /** False if the user isn't that person any more. */
    private fun keep(session: String, user: String, key: String, person: Person, token: Secret?): Boolean {
        val identity = jdbc.query(
            "SELECT id FROM identity WHERE user_id = ? AND issuer = ? AND subject = ?", { rs, _ -> rs.getString(1) }, user, person.issuer, person.subject,
        ).firstOrNull() ?: return false
        jdbc.update("UPDATE identity SET refreshes = ? WHERE id = ?", token != null, identity)
        if (token == null) return true
        val tokenKey = SealedTokens.newKey()
        val now = clock.millis()
        jdbc.update(
            "UPDATE session SET identity_id = ?, token_provider = ?, refresh_token = ?, token_key = ?, next_token_key = NULL, confirmed_at = ?, ask_at = ? WHERE id = ?",
            identity, person.provider, SealedTokens.seal(token.value.toByteArray(), tokenKey, session), SealedTokens.seal(tokenKey, SealedTokens.keyFrom(key), session),
            now, now + Refreshes.EVERY.toMillis(), session,
        )
        return true
    }

    fun find(key: String): SignedIn? {
        val hash = Keys.hash(key)
        val now = clock.millis()
        class Found(val who: SignedIn, val lastUsedAt: Long, val renewed: Boolean)
        val found = jdbc.query(
            """SELECT s.id, s.user_id, s.signed_in_at, s.last_used_at, s.key_hash, s.ask_at, u.administrator FROM session s JOIN app_user u ON u.id = s.user_id
               WHERE (s.key_hash = ? OR s.next_hash = ?) AND s.expires_at > ? AND u.disabled = ? AND ${membership.condition}""",
            { rs, _ ->
                Found(
                    SignedIn(rs.getString("user_id"), rs.getString("id"), rs.getBoolean("administrator"), rs.getLong("signed_in_at"), rs.getLong("ask_at").takeIf { !rs.wasNull() }),
                    rs.getLong("last_used_at"), rs.getString("key_hash") != hash,
                )
            },
            hash, hash, now, false, *membership.arguments(),
        ).firstOrNull() ?: return null
        // The phone has the new key and uses it: the old one is over.
        if (found.renewed) jdbc.update("UPDATE session SET key_hash = next_hash, next_hash = NULL, token_key = next_token_key, next_token_key = NULL WHERE next_hash = ?", hash)
        if (now - found.lastUsedAt > HOUR) db.write {
            // Not when the session has ended meanwhile, as their user may be gone too.
            if (jdbc.update("UPDATE session SET last_used_at = ? WHERE id = ?", now, found.who.sessionId) == 1) active(found.who.userId, now)
        }
        return found.who
    }

    fun isOfAdministrator(session: String): Boolean = jdbc.query(
        "SELECT 1 FROM session s JOIN app_user u ON u.id = s.user_id WHERE s.id = ? AND u.administrator = ? AND u.disabled = ?", { _, _ -> 1 }, session, true, false,
    ).isNotEmpty()

    /** Remembered beside the sessions, which go away when somebody signs out. */
    private fun active(user: String, now: Long) {
        jdbc.update("INSERT INTO user_activity (user_id, at) VALUES (?, ?) ON CONFLICT (user_id) DO UPDATE SET at = excluded.at", user, now)
    }

    /**
     * The old key goes on working until the new one is used, in case the answer never arrives. Both can open the provider's token until then.
     * If a newer key is in use already, the [old] one is over, also for this.
     */
    fun renew(who: SignedIn, old: String): NewKey {
        val key = Keys.new(Keys.SESSION)
        val expires = clock.millis() + lifetime
        val confirmed = db.write {
            val (sealed, confirmed) = jdbc.query(
                "SELECT token_key, confirmed_at FROM session WHERE id = ? AND key_hash = ?", { rs, _ -> rs.getString(1) to rs.getLong(2) }, who.sessionId, Keys.hash(old),
            ).firstOrNull() ?: throw ApiException(HttpStatus.UNAUTHORIZED, "not_signed_in", "Sign in first")
            val again = sealed?.let { SealedTokens.open(it, SealedTokens.keyFrom(old), who.sessionId) }?.let { SealedTokens.seal(it, SealedTokens.keyFrom(key), who.sessionId) }
            // The old key is asked for again, as on PostgreSQL the new one can have been used in between.
            val renewed = jdbc.update(
                "UPDATE session SET next_hash = ?, next_token_key = ?, expires_at = ? WHERE id = ? AND key_hash = ? AND COALESCE(token_key, '') = ?",
                Keys.hash(key), again, expires, who.sessionId, Keys.hash(old), sealed.orEmpty(),
            )
            if (renewed == 0) throw ApiException(HttpStatus.UNAUTHORIZED, "not_signed_in", "Sign in first")
            if (sealed == null) NONE else confirmed
        }
        return NewKey(key, earliest(expires, membership.until(who.userId, confirmed.takeIf { it != NONE })))
    }

    fun of(user: String, current: String): List<SessionInfo> = membership.until(user).let { until -> jdbc.query(
        "SELECT id, device, signed_in_at, last_used_at, expires_at, confirmed_at FROM session WHERE user_id = ? AND expires_at > ? ORDER BY last_used_at DESC, id",
        { rs, _ ->
            val confirmed = rs.getLong(6).takeIf { !rs.wasNull() }
            val ends = if (until == null || confirmed == null) until else membership.after(confirmed)
            SessionInfo(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4), earliest(rs.getLong(5), ends), rs.getString(1) == current)
        },
        user, clock.millis(),
    ) }

    private fun earliest(expires: Long, until: Long?) = if (until == null) expires else minOf(expires, until)

    /** The user is part of the question, so that nobody can end another one's session. */
    fun end(user: String, session: String): Boolean = jdbc.update("DELETE FROM session WHERE id = ? AND user_id = ?", session, user) > 0

    /** On all devices. What the provider can be asked with goes too, as it is in the same row. */
    fun endAll(user: String): Int = jdbc.update("DELETE FROM session WHERE user_id = ?", user)

    /** Those that can still be used. */
    fun usable(user: String): List<SessionInfo> = clock.millis().let { now -> of(user, "").filter { it.expiresAt > now } }

    /** How many of those there are: a question that goes with `app_user u`, with [usableArguments]. */
    val countUsable = "(SELECT COUNT(*) FROM session s WHERE s.user_id = u.id AND s.expires_at > ? AND ${membership.condition})"

    fun usableArguments(): Array<Any> = arrayOf(clock.millis(), *membership.arguments())

    /** Also a new key for this session that isn't used yet: somebody else with a copy of the old key can have asked for it. */
    fun endOthers(user: String, except: String) = db.write {
        jdbc.update("DELETE FROM session WHERE user_id = ? AND id <> ?", user, except)
        jdbc.update("UPDATE session SET next_hash = NULL, next_token_key = NULL WHERE id = ?", except)
        Unit
    }

    fun forgetExpired() {
        jdbc.update("DELETE FROM session WHERE expires_at <= ?", clock.millis())
        // When the setting was emptied, there is nothing to ask the provider about any more.
        jdbc.update("UPDATE session SET $WITHOUT_TOKEN WHERE refresh_token IS NOT NULL AND NOT EXISTS (SELECT 1 FROM identity i WHERE i.id = session.identity_id AND ${membership.decided})", *membership.issuer())
    }

    companion object {
        /** For an `UPDATE session SET`. */
        const val WITHOUT_TOKEN = "identity_id = NULL, token_provider = NULL, refresh_token = NULL, token_key = NULL, next_token_key = NULL, confirmed_at = NULL, ask_at = NULL"
        private const val HOUR = 3_600_000L
        private const val MOST = 50
        private const val NONE = -1L
    }
}
