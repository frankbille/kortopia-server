package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.db.Database
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * Where a provider's group decides who may use the app, being let in once isn't enough: the provider has to say so again within `KORTOPIA_GROUP_DAYS`.
 *
 * - A session with a refresh token stands by itself: [Refreshes] asks about it while it is in use, and its days begin again with each good answer.
 * - The others of the same user (from a provider that gives no such token, from a password, or from before) go by when the person last signed in there.
 *
 * It counts for everything a user who is known by such a provider does, however they signed in. Otherwise somebody could set a password while they are in the
 * group, and go on using it afterwards. Not for those a provider doesn't know, and not for an administrator with a password, who is the way in when the
 * provider is away. Without such a group there are no rules here, and nothing is asked of the database.
 */
@Component
class Membership(private val db: Database, private val clock: Clock, settings: KortopiaProperties) {
    private val issuers = settings.providers.values.filter { it.usersGroup.isNotBlank() }.map { it.issuer }.distinct()
    private val lasts = Duration.ofDays(settings.groupDays).toMillis()

    /** For a question about `app_user u` and their `session s`: true if it may be used now. With [arguments]. */
    val condition: String = if (issuers.isEmpty()) "TRUE" else """
        ($EXEMPT
         OR NOT EXISTS (SELECT 1 FROM identity i WHERE i.user_id = u.id AND i.issuer ${db.among})
         OR (s.refresh_token IS NOT NULL AND s.confirmed_at > ?)
         OR (s.refresh_token IS NULL AND EXISTS (SELECT 1 FROM identity i WHERE i.user_id = u.id AND i.issuer ${db.among} AND i.confirmed_at > ?)))"""

    fun arguments(): Array<Any> = if (issuers.isEmpty()) emptyArray() else db.list(issuers).let { arrayOf(it, clock.millis() - lasts, it, clock.millis() - lasts) }

    /**
     * Until when the user may use the app if the provider says nothing more. Null: no group decides that.
     *
     * @param confirmed the last good answer for a session with a refresh token
     */
    fun until(user: String, confirmed: Long? = null): Long? = lastSignIn(user)?.let { after(confirmed ?: it) }

    /** When the days after a good answer are over. */
    fun after(answer: Long): Long = answer + lasts

    private fun lastSignIn(user: String): Long? {
        if (issuers.isEmpty()) return null
        return db.jdbc.query(
            "SELECT MAX(COALESCE(i.confirmed_at, 0)) FROM identity i JOIN app_user u ON u.id = i.user_id WHERE u.id = ? AND i.issuer ${db.among} AND NOT $EXEMPT GROUP BY u.id",
            { rs, _ -> rs.getLong(1) }, user, db.list(issuers),
        ).firstOrNull()
    }

    /**
     * May the user begin a session with a password, or with a provider that has no group? Not when the one that decides gives refresh tokens: a session without
     * one would go on for days after they were taken out, and nobody would have asked.
     */
    fun allowsOtherWays(user: String): Boolean {
        if ((until(user) ?: return true) <= clock.millis()) return false
        return db.jdbc.query("SELECT 1 FROM identity WHERE user_id = ? AND refreshes = ? AND issuer ${db.among}", { _, _ -> 1 }, user, true, db.list(issuers)).isEmpty()
    }

    /** Has this provider given anybody a refresh token? */
    fun givesTokens(issuer: String): Boolean =
        db.jdbc.query("SELECT 1 FROM identity WHERE issuer = ? AND refreshes = ? LIMIT 1", { _, _ -> 1 }, issuer, true).isNotEmpty()

    /** For a question about `identity i`: is it from a provider whose group decides? With [issuer]. */
    val decided: String = if (issuers.isEmpty()) "FALSE" else "i.issuer ${db.among}"

    fun issuer(): Array<Any> = if (issuers.isEmpty()) emptyArray() else arrayOf(db.list(issuers))

    /** Does a group at this provider decide? Then a user can't take it away from themselves. */
    fun decides(issuer: String): Boolean = issuer in issuers

    /** They signed in at the provider just now, and it lets them in. */
    fun confirm(person: Person) {
        db.jdbc.update("UPDATE identity SET confirmed_at = ? WHERE issuer = ? AND subject = ?", clock.millis(), person.issuer, person.subject)
    }

    /** The provider was asked just now, and they aren't in the group. What they are signed in on ends, and what they had begun. Their portfolio stays. */
    fun refuse(issuer: String, subject: String) = db.write {
        db.jdbc.update("UPDATE identity SET confirmed_at = NULL WHERE issuer = ? AND subject = ?", issuer, subject)
        db.jdbc.update(
            """DELETE FROM session WHERE user_id IN (
                   SELECT u.id FROM app_user u JOIN identity i ON i.user_id = u.id WHERE i.issuer = ? AND i.subject = ? AND NOT $EXEMPT)""",
            issuer, subject,
        )
        db.jdbc.update("DELETE FROM oidc_attempt WHERE issuer = ? AND subject = ?", issuer, subject)
        Unit
    }

    companion object {
        /** An administrator with a password, `app_user u`. */
        const val EXEMPT = "(u.administrator AND u.password_hash IS NOT NULL)"
    }
}
