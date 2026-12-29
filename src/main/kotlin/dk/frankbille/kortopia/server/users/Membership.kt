package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.Settings
import dk.frankbille.kortopia.server.db.Database
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * Where a provider's group decides who may use the app, being let in once isn't enough: the provider has to say so again within
 * `KORTOPIA_GROUP_DAYS`. That counts for everything a user who is known by such a provider does, however they signed in. Otherwise somebody
 * could set a password while they are in the group, and go on using it afterwards.
 *
 * Not for those a provider doesn't know, and not for an administrator with a password, who is the way in when the provider is away.
 * Without such a group there are no rules here, and nothing is asked of the database.
 */
@Component
class Membership(private val db: Database, private val clock: Clock, settings: Settings) {
    private val issuers = settings.providers.values.filter { it.usersGroup.isNotBlank() }.map { it.issuer }.distinct()
    private val lasts = Duration.ofDays(settings.groupDays).toMillis()

    /** For a question about `app_user u`: true if they may use the app now. With [arguments]. */
    val condition: String = if (issuers.isEmpty()) "TRUE" else """
        ((u.administrator AND u.password_hash IS NOT NULL)
         OR NOT EXISTS (SELECT 1 FROM identity i WHERE i.user_id = u.id AND i.issuer ${db.among})
         OR EXISTS (SELECT 1 FROM identity i WHERE i.user_id = u.id AND i.issuer ${db.among} AND i.confirmed_at > ?))"""

    fun arguments(): Array<Any> = if (issuers.isEmpty()) emptyArray() else db.list(issuers).let { arrayOf(it, it, clock.millis() - lasts) }

    /** Until when the user may use the app without signing in with the provider again. Null: no group decides that. */
    fun until(user: String): Long? {
        if (issuers.isEmpty()) return null
        return db.jdbc.query(
            """SELECT MAX(COALESCE(i.confirmed_at, 0)) FROM identity i JOIN app_user u ON u.id = i.user_id
               WHERE u.id = ? AND i.issuer ${db.among} AND NOT (u.administrator AND u.password_hash IS NOT NULL) GROUP BY u.id""",
            { rs, _ -> rs.getLong(1) + lasts }, user, db.list(issuers),
        ).firstOrNull()
    }

    /** Can the user take this way in away from themselves? Not if it is what decides whether they may be here. */
    fun decides(issuer: String): Boolean = issuer in issuers

    /** The provider was asked just now, and lets them in. */
    fun confirm(person: Person) {
        db.jdbc.update("UPDATE identity SET confirmed_at = ? WHERE issuer = ? AND subject = ?", clock.millis(), person.issuer, person.subject)
    }

    /** The provider was asked just now, and they aren't in the group. What they are signed in on ends, and what they had begun. Their portfolio stays. */
    fun refuse(person: Person) = db.write {
        db.jdbc.update("UPDATE identity SET confirmed_at = NULL WHERE issuer = ? AND subject = ?", person.issuer, person.subject)
        db.jdbc.update(
            """DELETE FROM session WHERE user_id IN (
                   SELECT u.id FROM app_user u JOIN identity i ON i.user_id = u.id
                   WHERE i.issuer = ? AND i.subject = ? AND NOT (u.administrator AND u.password_hash IS NOT NULL))""",
            person.issuer, person.subject,
        )
        db.jdbc.update("DELETE FROM oidc_attempt WHERE issuer = ? AND subject = ?", person.issuer, person.subject)
        Unit
    }
}
