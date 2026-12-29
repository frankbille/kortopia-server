package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.administration.AdministrationService
import dk.frankbille.kortopia.server.administration.AdministratorActionType
import dk.frankbille.kortopia.server.db.Cursors
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.notFound
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component

/** An administrator who does something: with the key of their user, or in the backoffice, where they may have no user. */
sealed interface Acting {
    val sessionId: String
}

/**
 * All that an administrator can change, for the API and the backoffice alike, so that the two can't come to do different things. Who may call it is said in
 * [Security]; here is what not even an administrator can do. What is done is remembered in the same transaction: neither is there without the other.
 */
@Component
class Administration(
    private val db: Database, private val users: Users, private val sessions: Sessions, private val backoffice: BackofficeSessions, private val providers: Providers,
    private val cursors: Cursors, private val administrationService: AdministrationService,
) {
    private val jdbc = db.jdbc

    fun makeUser(by: Acting, username: String, email: String?, password: String?, administrator: Boolean): User =
        users.create(username, email, password, administrator, emailTrusted = true, first = { administrationService.requireAdministrator(by) }) {
            administrationService.recordAction(by, AdministratorActionType.USER_MADE, it.username)
            if (it.administrator) administrationService.recordAction(by, AdministratorActionType.MADE_ADMINISTRATOR, it.username)
        }

    /** Only what isn't null. */
    fun change(by: Acting, id: String, email: String? = null, password: String? = null, administrator: Boolean? = null, disabled: Boolean? = null): User =
        users.change(id, email, password, administrator, disabled) { user ->
            administrationService.requireAdministrator(by)
            if (disabled == true) notThemselves(by, user, "turn off")
            if (disabled != null && disabled != user.disabled) administrationService.recordAction(by, if (disabled) AdministratorActionType.USER_TURNED_OFF else AdministratorActionType.USER_TURNED_ON, user.username)
            if (administrator != null && administrator != user.administrator) administrationService.recordAction(by, if (administrator) AdministratorActionType.MADE_ADMINISTRATOR else AdministratorActionType.NO_LONGER_ADMINISTRATOR, user.username)
            if (password != null) administrationService.recordAction(by, AdministratorActionType.PASSWORD_SET, user.username)
            if (email != null) administrationService.recordAction(by, AdministratorActionType.EMAIL_SET, user.username)
        }

    /** With their portfolio, at once and for good. */
    fun delete(by: Acting, id: String) = users.delete(id) { user ->
        administrationService.requireAdministrator(by)
        notThemselves(by, user, "delete")
        administrationService.recordAction(by, AdministratorActionType.USER_DELETED, user.username)
    }

    fun forgetProviders(by: Acting, id: String) = db.write {
        administrationService.requireAdministrator(by)
        val user = users.byId(id) ?: throw Users.noUser()
        providers.forget(id)
        administrationService.recordAction(by, AdministratorActionType.PROVIDERS_FORGOTTEN, user.username)
    }

    /** On one device. */
    fun signOut(by: Acting, id: String, session: String) = db.write {
        administrationService.requireAdministrator(by)
        val user = users.byId(id) ?: throw Users.noUser()
        if (!sessions.end(id, session)) throw notFound("They aren't signed in on that device any more")
        administrationService.recordAction(by, AdministratorActionType.DEVICE_SIGNED_OUT, user.username)
    }

    /** On all devices, and in the backoffice, but for the one who asks. */
    fun signOutEverywhere(by: Acting, id: String) = db.write {
        administrationService.requireAdministrator(by)
        val user = users.byId(id) ?: throw Users.noUser()
        sessions.endAll(id)
        backoffice.endOf(id, except = by.sessionId)
        administrationService.recordAction(by, AdministratorActionType.USER_SIGNED_OUT, user.username)
    }

    /** Every app gets everything again. Needed after a backup has been put back, see [Cursors]. */
    fun fetchAgain(by: Acting) = cursors.expireAll {
        administrationService.requireAdministrator(by)
        administrationService.recordAction(by, AdministratorActionType.FETCH_AGAIN, null)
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

    private fun notThemselves(by: Acting, user: User, what: String) {
        if (isThemselves(by, user)) throw ApiException(HttpStatus.CONFLICT, "yourself", "You can't $what yourself")
    }
}
