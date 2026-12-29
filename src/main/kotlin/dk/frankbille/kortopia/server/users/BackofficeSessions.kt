package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.web.safeText
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.UUID

/** Who is signed in to the backoffice. They may have a user too, but don't need one. */
data class Administrator(override val sessionId: String, val name: String, val issuer: String, val subject: String) : Acting

/** The name somebody has at the provider, for others to see. Many providers have the email as the name, and only what is before the "@" is shown. */
fun shownName(name: String): String = safeText(name.substringBefore('@'), 60).ifEmpty { "administrator" }

/**
 * Sessions of the backoffice. They have nothing to do with those of the app: another table, another kind of key, and the key is in a cookie.
 * They end [LASTS] after signing in, however much they are used, because that is when the groups were read.
 */
@Component
class BackofficeSessions(private val db: Database, private val clock: Clock, private val settings: KortopiaProperties) {
    private val jdbc = db.jdbc

    /** Only for somebody who was in the [adminsGroup] a moment ago. */
    fun begin(person: Person, adminsGroup: String): String {
        val key = Keys.new(Keys.BACKOFFICE)
        val now = clock.millis()
        val name = person.name?.take(60)?.ifBlank { null } ?: "administrator"
        db.write {
            jdbc.update(
                """INSERT INTO backoffice_session (id, key_hash, provider, issuer, subject, admins_group, name, signed_in_at, expires_at)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                UUID.randomUUID().toString(), Keys.hash(key), person.provider, person.issuer, person.subject, adminsGroup, name, now, now + LASTS.toMillis(),
            )
            jdbc.update(
                """INSERT INTO backoffice_administrator (issuer, subject, name, signed_in_at) VALUES (?, ?, ?, ?)
                   ON CONFLICT (issuer, subject) DO UPDATE SET name = excluded.name, signed_in_at = excluded.signed_in_at""",
                person.issuer, person.subject, shownName(name), now,
            )
        }
        return key
    }

    /**
     * Is the person of the [session] the [user]? Both are names of tables in the statement. Also when an administrator or they themselves undid that, unless they are
     * another user now: otherwise that would be a way back in for somebody who is turned off.
     */
    private fun isTheSame(session: String, user: String) = """(
        EXISTS (SELECT 1 FROM identity i WHERE i.user_id = $user.id AND i.issuer = $session.issuer AND i.subject = $session.subject)
        OR EXISTS (SELECT 1 FROM identity_past p WHERE p.user_id = $user.id AND p.issuer = $session.issuer AND p.subject = $session.subject)
           AND NOT EXISTS (SELECT 1 FROM identity i WHERE i.issuer = $session.issuer AND i.subject = $session.subject))"""

    /** Nobody when the settings have changed since, or when the user they have here was turned off. */
    fun find(key: String): Administrator? {
        if (key.length > 100 || !key.startsWith(Keys.BACKOFFICE)) return null
        class Found(val who: Administrator, val provider: String, val group: String)
        val found = jdbc.query(
            """SELECT s.id, s.name, s.issuer, s.subject, s.provider, s.admins_group FROM backoffice_session s
               WHERE s.key_hash = ? AND s.expires_at > ? AND NOT EXISTS (SELECT 1 FROM app_user u WHERE u.disabled = ? AND ${isTheSame("s", "u")})""",
            { rs, _ -> Found(Administrator(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)), rs.getString(5), rs.getString(6)) },
            Keys.hash(key), clock.millis(), true,
        ).firstOrNull() ?: return null
        val provider = settings.backofficeProviders[found.provider]
        return found.who.takeIf { provider != null && provider.issuer == it.issuer && provider.adminsGroup == found.group }
    }

    fun end(session: String) {
        jdbc.update("DELETE FROM backoffice_session WHERE id = ?", session)
    }

    /** Everywhere they are signed in to the backoffice. The provider says that they are no longer an administrator. */
    fun endAll(issuer: String, subject: String) {
        jdbc.update("DELETE FROM backoffice_session WHERE issuer = ? AND subject = ?", issuer, subject)
        jdbc.update("DELETE FROM backoffice_administrator WHERE issuer = ? AND subject = ?", issuer, subject)
    }

    /** Everywhere the [user] is signed in to the backoffice. Their group may still let them in again. */
    fun endOf(user: String, except: String? = null): Int = jdbc.update(
        "DELETE FROM backoffice_session WHERE id <> ? AND EXISTS (SELECT 1 FROM app_user u WHERE u.id = ? AND ${isTheSame("backoffice_session", "u")})",
        except.orEmpty(), user,
    )

    fun isThere(session: String): Boolean = jdbc.query("SELECT 1 FROM backoffice_session WHERE id = ?", { _, _ -> 1 }, session).isNotEmpty()

    fun forgetExpired() {
        val now = clock.millis()
        jdbc.update("DELETE FROM backoffice_session WHERE expires_at <= ?", now)
        // Nobody says so when somebody never comes back.
        jdbc.update("DELETE FROM backoffice_administrator WHERE signed_in_at <= ?", now - Duration.ofDays(365).toMillis())
    }

    companion object {
        val LASTS: Duration = Duration.ofHours(8)
    }
}
