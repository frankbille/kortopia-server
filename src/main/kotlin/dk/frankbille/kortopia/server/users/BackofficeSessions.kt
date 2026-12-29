package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.Settings
import dk.frankbille.kortopia.server.db.Database
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.UUID

/** Who is signed in to the backoffice. They may have a user too, but don't need one. */
data class Administrator(val sessionId: String, val name: String, val issuer: String, val subject: String)

/**
 * Sessions of the backoffice. They have nothing to do with those of the app: another table, another kind of key, and the key is in a cookie.
 * They end [LASTS] after signing in, however much they are used, because that is when the groups were read.
 */
@Component
class BackofficeSessions(db: Database, private val clock: Clock, private val settings: Settings) {
    private val jdbc = db.jdbc

    /** Only for somebody who was in the [adminsGroup] a moment ago. */
    fun begin(person: Person, adminsGroup: String): String {
        val key = Keys.new(Keys.BACKOFFICE)
        val now = clock.millis()
        jdbc.update(
            """INSERT INTO backoffice_session (id, key_hash, provider, issuer, subject, admins_group, name, signed_in_at, expires_at)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            UUID.randomUUID().toString(), Keys.hash(key), person.provider, person.issuer, person.subject, adminsGroup,
            person.name?.take(60)?.ifBlank { null } ?: "administrator", now, now + LASTS.toMillis(),
        )
        return key
    }

    /** Nobody when the settings have changed since, or when the user they have here was turned off. */
    fun find(key: String): Administrator? {
        if (key.length > 100 || !key.startsWith(Keys.BACKOFFICE)) return null
        class Found(val who: Administrator, val provider: String, val group: String)
        val found = jdbc.query(
            """SELECT s.id, s.name, s.issuer, s.subject, s.provider, s.admins_group FROM backoffice_session s
               WHERE s.key_hash = ? AND s.expires_at > ? AND NOT EXISTS (
                   SELECT 1 FROM identity i JOIN app_user u ON u.id = i.user_id WHERE i.issuer = s.issuer AND i.subject = s.subject AND u.disabled = ?)""",
            { rs, _ -> Found(Administrator(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)), rs.getString(5), rs.getString(6)) },
            Keys.hash(key), clock.millis(), true,
        ).firstOrNull() ?: return null
        val provider = settings.backofficeProviders[found.provider]
        return found.who.takeIf { provider != null && provider.issuer == it.issuer && provider.adminsGroup == found.group }
    }

    fun end(session: String) {
        jdbc.update("DELETE FROM backoffice_session WHERE id = ?", session)
    }

    /** Everywhere they are signed in to the backoffice. */
    fun endAll(issuer: String, subject: String) {
        jdbc.update("DELETE FROM backoffice_session WHERE issuer = ? AND subject = ?", issuer, subject)
    }

    fun forgetExpired() {
        jdbc.update("DELETE FROM backoffice_session WHERE expires_at <= ?", clock.millis())
    }

    companion object {
        val LASTS: Duration = Duration.ofHours(8)
    }
}
