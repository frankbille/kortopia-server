package dk.frankbille.kortopia.server.user.administration

import dk.frankbille.kortopia.server.account.UserDeletionService
import dk.frankbille.kortopia.server.administration.AdministrationService
import dk.frankbille.kortopia.server.administration.AdministratorActionType.DEVICE_SIGNED_OUT
import dk.frankbille.kortopia.server.administration.AdministratorActionType.EMAIL_SET
import dk.frankbille.kortopia.server.administration.AdministratorActionType.MADE_ADMINISTRATOR
import dk.frankbille.kortopia.server.administration.AdministratorActionType.NO_LONGER_ADMINISTRATOR
import dk.frankbille.kortopia.server.administration.AdministratorActionType.PASSWORD_SET
import dk.frankbille.kortopia.server.administration.AdministratorActionType.PROVIDERS_FORGOTTEN
import dk.frankbille.kortopia.server.administration.AdministratorActionType.USER_DELETED
import dk.frankbille.kortopia.server.administration.AdministratorActionType.USER_MADE
import dk.frankbille.kortopia.server.administration.AdministratorActionType.USER_SIGNED_OUT
import dk.frankbille.kortopia.server.administration.AdministratorActionType.USER_TURNED_OFF
import dk.frankbille.kortopia.server.administration.AdministratorActionType.USER_TURNED_ON
import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_FOUND
import dk.frankbille.kortopia.server.exceptions.ErrorCode.YOURSELF
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.provider.ProviderUserService
import dk.frankbille.kortopia.server.session.ActingAdministrator
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.session.SignedInUser
import dk.frankbille.kortopia.server.user.IdentityService
import dk.frankbille.kortopia.server.user.NewUser
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionOperations

/**
 * What an administrator can do with the users, for the API and the backoffice alike, so that the two can't come to do
 * different things. Who may call it is said in `SecurityConfiguration`; here is what not even an administrator can do.
 */
@Service
class UserAdministrationService(
    private val administrationService: AdministrationService,
    private val userService: UserService,
    private val userDeletionService: UserDeletionService,
    private val identityService: IdentityService,
    private val providerUserService: ProviderUserService,
    private val sessionService: SessionService,
    private val backofficeSessionService: BackofficeSessionService,
    private val transaction: TransactionOperations,
) {

    fun findUsers(): List<User> = userService.findUsers()

    fun createUser(
        administrator: ActingAdministrator,
        input: CreateUserInput,
    ): User {
        val newUser =
            userService.prepareNewUser(
                NewUser(
                    username = input.username,
                    email = input.email,
                    password = input.password,
                    isAdministrator = input.administrator,
                    isEmailTrusted = true,
                ),
            )
        return transaction.execute {
            administrationService.requireAdministrator(administrator)
            val user = userService.saveNewUser(newUser)
            administrationService.recordAction(administrator, USER_MADE, user.username)
            if (user.isAdministrator) {
                administrationService.recordAction(administrator, MADE_ADMINISTRATOR, user.username)
            }
            user
        }
    }

    /** The user's sessions end when they are turned off or get another password. */
    fun changeUser(
        administrator: ActingAdministrator,
        userId: String,
        input: ChangeUserInput,
    ): User {
        val username = userService.getUser(userId).username
        val passwordHash = input.password?.let { userService.hashNewPassword(it, username) }
        val email = input.email?.let(userService::checkNewEmail)
        return transaction.execute {
            administrationService.requireAdministrator(administrator)
            val user = userService.getUser(userId)
            if (input.disabled == true) {
                requireAnotherUser(administrator, user, "turn off")
            }
            recordChanges(administrator, user, input)
            if (input.administrator == false || input.disabled == true) {
                userService.getUserWhoIsNotNeeded(userId)
            }
            email?.let { userService.changeEmail(user, it) }
            input.administrator?.let { user.isAdministrator = it }
            input.disabled?.let { user.isDisabled = it }
            passwordHash?.let { user.passwordHash = it }
            userService.saveChangedUser(user)
            endSessionsAfterChange(userId, input)
            user
        }
    }

    private fun recordChanges(
        administrator: ActingAdministrator,
        user: User,
        input: ChangeUserInput,
    ) {
        if (input.disabled != null && input.disabled != user.isDisabled) {
            val type = if (input.disabled) USER_TURNED_OFF else USER_TURNED_ON
            administrationService.recordAction(administrator, type, user.username)
        }
        if (input.administrator != null && input.administrator != user.isAdministrator) {
            val type = if (input.administrator) MADE_ADMINISTRATOR else NO_LONGER_ADMINISTRATOR
            administrationService.recordAction(administrator, type, user.username)
        }
        if (input.password != null) {
            administrationService.recordAction(administrator, PASSWORD_SET, user.username)
        }
        if (input.email != null) {
            administrationService.recordAction(administrator, EMAIL_SET, user.username)
        }
    }

    private fun endSessionsAfterChange(
        userId: String,
        input: ChangeUserInput,
    ) {
        if (input.password != null || input.disabled == true) {
            sessionService.endSessions(userId)
        }
        if (input.disabled != null) {
            // None of them was let in while the user was turned off, and none may come back afterwards.
            backofficeSessionService.endSessionsOfUser(userId)
        }
    }

    /** With their portfolio, at once and for good. */
    @Transactional
    fun deleteUser(
        administrator: ActingAdministrator,
        userId: String,
    ) {
        administrationService.requireAdministrator(administrator)
        val user = userService.getUser(userId)
        requireAnotherUser(administrator, user, "delete")
        administrationService.recordAction(administrator, USER_DELETED, user.username)
        userDeletionService.deleteUser(userId)
    }

    @Transactional
    fun forgetIdentities(
        administrator: ActingAdministrator,
        userId: String,
    ) {
        administrationService.requireAdministrator(administrator)
        val user = providerUserService.forgetIdentities(userId)
        administrationService.recordAction(administrator, PROVIDERS_FORGOTTEN, user.username)
    }

    /** On one device. */
    @Transactional
    fun signOut(
        administrator: ActingAdministrator,
        userId: String,
        sessionId: String,
    ) {
        administrationService.requireAdministrator(administrator)
        val user = userService.getUser(userId)
        if (!sessionService.endSession(userId, sessionId)) {
            throw DeviceNotSignedInException()
        }
        administrationService.recordAction(administrator, DEVICE_SIGNED_OUT, user.username)
    }

    /** On all devices, and in the backoffice, but for the one who asks. */
    @Transactional
    fun signOutEverywhere(
        administrator: ActingAdministrator,
        userId: String,
    ) {
        administrationService.requireAdministrator(administrator)
        val user = userService.getUser(userId)
        sessionService.endSessions(userId)
        backofficeSessionService.endSessionsOfUser(userId, exceptSessionId = administrator.sessionId)
        administrationService.recordAction(administrator, USER_SIGNED_OUT, user.username)
    }

    /**
     * Is it their own user? For somebody in the backoffice, it is the one that is tied to them at the provider,
     * whichever way they came. It may also be one with the same name that isn't tied to anybody there, while they have
     * no other: that is how [ProviderUserService] sees whose it can be, and it is better to be too careful. One that was
     * tied to them is still theirs, or they could undo that first.
     */
    fun isOwnUser(
        administrator: ActingAdministrator,
        user: User,
    ): Boolean =
        when (administrator) {
            is SignedInUser -> user.id == administrator.userId
            is BackofficeAdministrator -> isUserOf(administrator, user)
        }

    private fun isUserOf(
        administrator: BackofficeAdministrator,
        user: User,
    ): Boolean {
        if (identityService.wasTiedTo(user.id, administrator.issuer, administrator.subject)) {
            return true
        }
        val identity = identityService.findIdentity(administrator.issuer, administrator.subject)
        return if (identity == null) {
            hasTheNameOf(administrator, user) && !identityService.isKnownAt(administrator.issuer, user.id)
        } else {
            identity.userId == user.id
        }
    }

    /** The name at the provider can be an email, whose first part then is the name. */
    private fun hasTheNameOf(
        administrator: BackofficeAdministrator,
        user: User,
    ): Boolean =
        listOf(administrator.name, administrator.name.substringBefore('@'))
            .mapNotNull(providerUserService::findUsernameFor)
            .any { User.keyOf(it) == user.usernameKey }

    private fun requireAnotherUser(
        administrator: ActingAdministrator,
        user: User,
        action: String,
    ) {
        if (isOwnUser(administrator, user)) {
            throw OwnUserException(action)
        }
    }
}

class DeviceNotSignedInException :
    ErrorCodeException("They aren't signed in on that device any more", NOT_FOUND, HttpStatus.NOT_FOUND)

class OwnUserException(
    action: String,
) : ErrorCodeException("You can't $action yourself", YOURSELF, HttpStatus.CONFLICT)
