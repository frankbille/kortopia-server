package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.db.Cursors
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.password.PasswordRules
import dk.frankbille.kortopia.server.password.PasswordService
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.invalid
import java.text.Normalizer
import java.time.Clock
import java.util.Locale
import java.util.UUID
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Component

data class User(
    val id: String,
    val username: String,
    val email: String?,
    val emailTrusted: Boolean,
    val passwordHash: String?,
    val administrator: Boolean,
    val disabled: Boolean,
    val createdAt: Long,
)

data class Identity(val id: String, val provider: String, val email: String?)

/** Users and the rules about them. Hashing a password is slow, so it is done before a transaction begins. */
@Component
class Users(
    private val db: Database, private val passwords: PasswordService, private val clock: Clock, private val cursors: Cursors, private val backoffice: BackofficeSessions,
) {
    private val jdbc = db.jdbc

    fun all(): List<User> = jdbc.query("SELECT * FROM app_user ORDER BY username_key", row)

    fun none(): Boolean = jdbc.queryForObject<Int>("SELECT COUNT(*) FROM app_user") == 0

    fun byId(id: String): User? = jdbc.query("SELECT * FROM app_user WHERE id = ?", row, id).firstOrNull()

    /** An "@" can't be in a username, so one person's username can never be another one's email. */
    fun byLogin(login: String): User? =
        jdbc.query("SELECT * FROM app_user WHERE ${if ('@' in login) "email_key" else "username_key"} = ?", row, key(login)).firstOrNull()

    /** @param emailTrusted only when an administrator wrote the email. See [Providers]. */
    fun create(username: String, email: String?, password: String?, administrator: Boolean, emailTrusted: Boolean): User =
        create(username, email, password, administrator, emailTrusted, {}) {}

    /**
     * @param first what may stop it, and takes the locks that others take before they look at the users
     * @param also what has to be saved together with it
     */
    fun create(username: String, email: String?, password: String?, administrator: Boolean, emailTrusted: Boolean, first: () -> Unit, also: (User) -> Unit): User {
        val name = Normalizer.normalize(username, Normalizer.Form.NFKC)
        if (!name.matches(USERNAME)) throw invalid("A username has 2 to 40 letters, digits, dots, dashes or underscores")
        val address = email?.trim()?.ifEmpty { null }?.also(::checkEmail)
        val hash = password?.let { hash(it, name) }
        val user = User(UUID.randomUUID().toString(), name, address, emailTrusted && address != null, hash, administrator, false, clock.millis())
        return unique {
            first()
            jdbc.update(
                """INSERT INTO app_user (id, username, username_key, email, email_key, email_trusted, password_hash, administrator, disabled,
                                         portfolio_rev, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?) ON CONFLICT DO NOTHING""",
                user.id, name, key(name), address, address?.let(::key), user.emailTrusted, hash, administrator, false, user.createdAt,
            )
            (byId(user.id) ?: throw taken()).also(also)
        }
    }

    fun change(id: String, email: String?, password: String?, administrator: Boolean?, disabled: Boolean?): User = change(id, email, password, administrator, disabled) {}

    /**
     * Written by an administrator. Ends the user's sessions when they are disabled or get another password.
     *
     * @param first what has to be saved together with it, or stops it. It gets the user as they were
     */
    fun change(id: String, email: String?, password: String?, administrator: Boolean?, disabled: Boolean?, first: (User) -> Unit): User {
        val before = byId(id) ?: throw noUser()
        val hash = password?.let { hash(it, before.username) }
        val address = email?.trim()?.also { if (it.isNotEmpty()) checkEmail(it) }
        return unique {
            first(byId(id) ?: throw noUser())
            if (administrator == false || disabled == true) keepAnAdministrator(id)
            if (address != null) {
                val key = address.ifEmpty { null }?.let(::key)
                if (key != null && jdbc.queryForObject<Int>("SELECT COUNT(*) FROM app_user WHERE email_key = ? AND id <> ?", key, id) != 0) throw taken()
                jdbc.update("UPDATE app_user SET email = ?, email_key = ?, email_trusted = ? WHERE id = ?", address.ifEmpty { null }, key, key != null, id)
            }
            if (administrator != null) jdbc.update("UPDATE app_user SET administrator = ? WHERE id = ?", administrator, id)
            if (disabled != null) jdbc.update("UPDATE app_user SET disabled = ? WHERE id = ?", disabled, id)
            if (hash != null) jdbc.update("UPDATE app_user SET password_hash = ? WHERE id = ?", hash, id)
            if (hash != null || disabled == true) jdbc.update("DELETE FROM session WHERE user_id = ?", id)
            if (disabled != null) backoffice.endOf(id) // none of them was let in while the user was turned off, and none may come back afterwards
            byId(id) ?: throw noUser()
        }
    }

    /** By the user. The session it is done in goes on, all others end. */
    fun setPassword(user: User, password: String, session: String) {
        val hash = hash(password, user.username)
        db.write {
            jdbc.update("UPDATE app_user SET password_hash = ? WHERE id = ?", hash, user.id)
            jdbc.update("DELETE FROM session WHERE user_id = ? AND id <> ?", user.id, session)
            jdbc.update("UPDATE session SET next_hash = NULL, next_token_key = NULL WHERE id = ?", session) // as in Sessions.endOthers
        }
    }

    /** With everything that is theirs: the tables refer to the user with ON DELETE CASCADE. */
    fun delete(id: String) = delete(id) {}

    /** @param first what has to be saved together with it, or stops it */
    fun delete(id: String, first: (User) -> Unit) = db.write {
        first(byId(id) ?: throw noUser())
        keepAnAdministrator(id)
        backoffice.endOf(id)
        if (jdbc.update("DELETE FROM app_user WHERE id = ?", id) == 0) throw noUser()
    }

    fun identities(user: String): List<Identity> =
        jdbc.query("SELECT id, provider, email FROM identity WHERE user_id = ? ORDER BY created_at", { rs, _ -> Identity(rs.getString(1), rs.getString(2), rs.getString(3)) }, user)

    fun hash(password: String, username: String, shortest: Int = PasswordRules.SHORTEST): String {
        PasswordRules.findProblem(password, username, shortest)?.let { throw ApiException(HttpStatus.BAD_REQUEST, "bad_password", it) }
        return passwords.hash(password)
    }

    private fun keepAnAdministrator(except: String) {
        cursors.oneAtATime() // so that two administrators can't remove each other
        whyNeeded(byId(except) ?: throw noUser())?.let { throw ApiException(HttpStatus.CONFLICT, "last_administrator", it) }
    }

    /**
     * Why this user can't be turned off, be deleted or stop being an administrator. Null if they can.
     *
     * There has to be an administrator, and one with a password for as long as there is one: when the provider is away, that is the only way in. The settings make
     * a new one only when there are no users at all, so they don't help on a server that is in use.
     */
    fun whyNeeded(user: User): String? {
        if (!user.administrator || user.disabled) return null
        val others = jdbc.query("SELECT password_hash IS NOT NULL FROM app_user WHERE administrator = ? AND disabled = ? AND id <> ?", { rs, _ -> rs.getBoolean(1) }, true, false, user.id)
        return when {
            others.isEmpty() -> "The server needs an administrator"
            user.passwordHash != null && others.none { it } -> "The server needs an administrator with a password: it is the way in when the provider is away"
            else -> null
        }
    }

    private fun checkEmail(email: String) {
        if (email.length > 254 || !email.matches(EMAIL)) throw invalid("That isn't an email address")
    }

    private fun <T : Any> unique(work: () -> T): T = try {
        db.write(work)
    } catch (_: DuplicateKeyException) {
        throw taken()
    }

    companion object {
        val USERNAME = Regex("""[\p{L}\p{N}._-]{2,40}""")
        private val EMAIL = Regex("""[^\s@\p{Cntrl}]{1,64}@[^\s@\p{Cntrl}]{1,189}""")

        fun key(text: String): String = Normalizer.normalize(text.trim(), Normalizer.Form.NFKC).lowercase(Locale.ROOT)

        private fun taken() = ApiException(HttpStatus.CONFLICT, "taken", "Another user has that username or email")
        fun noUser() = ApiException(HttpStatus.NOT_FOUND, "not_found", "There is no such user")

        val row = RowMapper { rs, _ ->
            User(
                rs.getString("id"), rs.getString("username"), rs.getString("email"), rs.getBoolean("email_trusted"), rs.getString("password_hash"),
                rs.getBoolean("administrator"), rs.getBoolean("disabled"), rs.getLong("created_at"),
            )
        }
    }
}
