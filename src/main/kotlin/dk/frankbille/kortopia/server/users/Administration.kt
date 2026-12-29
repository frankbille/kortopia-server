package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.db.Cursors
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.invalid
import dk.frankbille.kortopia.server.web.notFound
import dk.frankbille.kortopia.server.web.remembered
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.UUID

/** An administrator who does something: with the key of their user, or in the backoffice, where they may have no user. */
sealed interface Acting {
    val sessionId: String
}

/** What an administrator can do that is remembered. The names are in the database. */
enum class Deed {
    USER_MADE, USER_TURNED_OFF, USER_TURNED_ON, USER_DELETED, USER_SIGNED_OUT, DEVICE_SIGNED_OUT, PASSWORD_SET, EMAIL_SET, MADE_ADMINISTRATOR, NO_LONGER_ADMINISTRATOR,
    PROVIDERS_FORGOTTEN, KEY_MADE, KEY_WITHDRAWN, FETCH_AGAIN,
}

/** One line of what administrators did. [inBackoffice]: otherwise it was through the API. */
data class Done(val at: Long, val who: String, val inBackoffice: Boolean, val what: Deed?, val about: String?)

/**
 * All that an administrator can change, for the API and the backoffice alike, so that the two can't come to do different things. Who may call it is said in
 * [Security]; here is what not even an administrator can do. What is done is remembered in the same transaction: neither is there without the other.
 */
@Component
class Administration(
    private val db: Database, private val users: Users, private val sessions: Sessions, private val backoffice: BackofficeSessions, private val providers: Providers,
    private val keys: SyncKeys, private val cursors: Cursors, private val clock: Clock,
) {
    private val jdbc = db.jdbc

    fun makeUser(by: Acting, username: String, email: String?, password: String?, administrator: Boolean): User =
        users.create(username, email, password, administrator, emailTrusted = true, first = { check(by) }) {
            remember(by, Deed.USER_MADE, it.username)
            if (it.administrator) remember(by, Deed.MADE_ADMINISTRATOR, it.username)
        }

    /** Only what isn't null. */
    fun change(by: Acting, id: String, email: String? = null, password: String? = null, administrator: Boolean? = null, disabled: Boolean? = null): User =
        users.change(id, email, password, administrator, disabled) { user ->
            check(by)
            if (disabled == true) notThemselves(by, user, "turn off")
            if (disabled != null && disabled != user.disabled) remember(by, if (disabled) Deed.USER_TURNED_OFF else Deed.USER_TURNED_ON, user.username)
            if (administrator != null && administrator != user.administrator) remember(by, if (administrator) Deed.MADE_ADMINISTRATOR else Deed.NO_LONGER_ADMINISTRATOR, user.username)
            if (password != null) remember(by, Deed.PASSWORD_SET, user.username)
            if (email != null) remember(by, Deed.EMAIL_SET, user.username)
        }

    /** With their portfolio, at once and for good. */
    fun delete(by: Acting, id: String) = users.delete(id) { user ->
        check(by)
        notThemselves(by, user, "delete")
        remember(by, Deed.USER_DELETED, user.username)
    }

    fun forgetProviders(by: Acting, id: String) = db.write {
        check(by)
        val user = users.byId(id) ?: throw Users.noUser()
        providers.forget(id)
        remember(by, Deed.PROVIDERS_FORGOTTEN, user.username)
    }

    /** On one device. */
    fun signOut(by: Acting, id: String, session: String) = db.write {
        check(by)
        val user = users.byId(id) ?: throw Users.noUser()
        if (!sessions.end(id, session)) throw notFound("They aren't signed in on that device any more")
        remember(by, Deed.DEVICE_SIGNED_OUT, user.username)
    }

    /** On all devices, and in the backoffice, but for the one who asks. */
    fun signOutEverywhere(by: Acting, id: String) = db.write {
        check(by)
        val user = users.byId(id) ?: throw Users.noUser()
        sessions.endAll(id)
        backoffice.endOf(id, except = by.sessionId)
        remember(by, Deed.USER_SIGNED_OUT, user.username)
    }

    /** @param id made before by the one who asks, so that the same request twice doesn't make two keys */
    fun makeKey(by: Acting, name: String, id: String = UUID.randomUUID().toString()): NewSyncKey {
        // What isn't text as a database keeps it doesn't come back the same from its bytes.
        if (name.isBlank() || name.length > 100 || name.any { it.isISOControl() } || String(name.toByteArray()) != name) throw invalid("The key needs a name of at most 100 characters")
        return db.write {
            check(by)
            if (keys.byId(id) != null) {
                throw ApiException(HttpStatus.CONFLICT, "taken", "This key has been made already, and is only shown once. If you don't have it, withdraw it and make another")
            }
            remember(by, Deed.KEY_MADE, name)
            keys.create(name, id)
        }
    }

    fun withdrawKey(by: Acting, id: String) = db.write {
        check(by)
        val key = keys.byId(id) ?: throw noKey()
        if (!keys.delete(id)) throw noKey()
        remember(by, Deed.KEY_WITHDRAWN, key.name)
    }

    /** Every app gets everything again. Needed after a backup has been put back, see [Cursors]. */
    fun fetchAgain(by: Acting) = cursors.expireAll {
        check(by)
        remember(by, Deed.FETCH_AGAIN, null)
    }

    /**
     * Is it their own user? For somebody in the backoffice, it is the one that is tied to them at the provider, whichever way they came. It may also be one with the
     * same name that isn't tied to anybody there, while they have no other: that is how [Providers] sees whose it can be, and it is better to be too careful.
     * One that was tied to them is still theirs, or they could undo that first.
     */
    fun isThemselves(by: Acting, user: User): Boolean = when (by) {
        is SignedIn -> user.id == by.userId
        is Administrator -> {
            val own = jdbc.query("SELECT user_id FROM identity WHERE issuer = ? AND subject = ?", { rs, _ -> rs.getString(1) }, by.issuer, by.subject).firstOrNull()
            val before = jdbc.query("SELECT 1 FROM identity_past WHERE issuer = ? AND subject = ? AND user_id = ?", { _, _ -> 1 }, by.issuer, by.subject, user.id).isNotEmpty()
            before || if (own != null) own == user.id else hasTheNameOf(by, user) && !providers.hasAnother(user.id, by.issuer)
        }
    }

    /** The name at the provider can be an email, whose first part then is the name. */
    private fun hasTheNameOf(by: Administrator, user: User) =
        listOf(by.name, by.name.substringBefore('@')).any { name -> providers.nameFor(name)?.let(Users::key) == Users.key(user.username) }

    fun count(): Long = jdbc.queryForObject<Long>("SELECT COUNT(*) FROM administrator_action")!!

    /** The newest first. */
    fun done(limit: Int, offset: Long): List<Done> = jdbc.query(
        "SELECT at, who, way, what, about FROM administrator_action ORDER BY number DESC LIMIT ? OFFSET ?",
        { rs, _ -> Done(rs.getLong(1), rs.getString(2), rs.getString(3) == BACKOFFICE_WAY, Deed.entries.firstOrNull { it.name == rs.getString(4) }, rs.getString(5)) }, limit, offset,
    )

    private fun notThemselves(by: Acting, user: User, what: String) {
        if (isThemselves(by, user)) throw ApiException(HttpStatus.CONFLICT, "yourself", "You can't $what yourself")
    }

    /**
     * One administrator at a time, and only while they still are one: somebody who was just turned off doesn't get to finish turning off another. The rules looked
     * before the transaction, and it may have waited for that very change.
     */
    private fun check(by: Acting) {
        cursors.oneAtATime()
        val still = when (by) {
            is SignedIn -> jdbc.query(
                "SELECT 1 FROM session s JOIN app_user u ON u.id = s.user_id WHERE s.id = ? AND u.administrator = ? AND u.disabled = ?", { _, _ -> 1 }, by.sessionId, true, false,
            ).isNotEmpty()
            is Administrator -> backoffice.isThere(by.sessionId)
        }
        if (!still) throw ApiException(HttpStatus.UNAUTHORIZED, "not_signed_in", "Sign in first")
    }

    private fun remember(by: Acting, what: Deed, about: String?) {
        val who = when (by) {
            is SignedIn -> users.byId(by.userId)?.username.orEmpty()
            is Administrator -> shownName(by.name)
        }
        // The next number is only taken once, as there is one at a time: see check.
        jdbc.update(
            "INSERT INTO administrator_action (number, at, who, way, what, about) SELECT COALESCE(MAX(number), 0) + 1, ?, ?, ?, ?, ? FROM administrator_action",
            clock.millis(), who, if (by is Administrator) BACKOFFICE_WAY else "api", what.name, about?.let { remembered(it, 100) },
        )
    }

    private fun noKey() = notFound("There is no such key")

    private companion object {
        const val BACKOFFICE_WAY = "backoffice"
    }
}
