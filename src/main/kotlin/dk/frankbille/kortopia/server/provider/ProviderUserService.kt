package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.exceptions.ErrorCode.LAST_WAY_IN
import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_FOUND
import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_IN_GROUP
import dk.frankbille.kortopia.server.exceptions.ErrorCode.NO_USER
import dk.frankbille.kortopia.server.exceptions.ErrorCode.PROVIDER_DECIDES
import dk.frankbille.kortopia.server.exceptions.ErrorCode.TAKEN
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.MembershipService
import dk.frankbille.kortopia.server.session.ProviderPerson
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.user.IdentityService
import dk.frankbille.kortopia.server.user.NewUser
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.user.UserTakenException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionOperations

private const val LONGEST_NAME = 30
private const val MOST_NAMES_TO_TRY = 1000
private const val NAME_OF_THE_NAMELESS = "user"

/** Which user somebody from a provider is. */
@Service
class ProviderUserService(
    private val userService: UserService,
    private val identityService: IdentityService,
    private val membershipService: MembershipService,
    private val sessionService: SessionService,
    private val backofficeSessionService: BackofficeSessionService,
    private val transaction: TransactionOperations,
    private val properties: KortopiaProperties,
) {

    /**
     * The user of a person: the one they are known as already, else the one an administrator made for their email.
     *
     * An email is only believed when the provider has verified it **and** an administrator wrote it on the user. If users
     * could write it themselves, somebody could put your email on theirs and wait for you to sign in to it. An
     * administrator is never found by email.
     *
     * Where a group decides who may use the app, those in it get a user the first time, and nobody else gets in. But not
     * when there is a user here that may be theirs, with the same email or name: they would be given an empty portfolio
     * next to their own, or be let in again after being turned off.
     */
    fun findOrCreateUser(person: ProviderPerson): User {
        if (person.isInUsersGroup == false) {
            throw NotInGroupException()
        }
        return try {
            transaction.execute { findOrCreateOnce(person) }
        } catch (_: DataIntegrityViolationException) {
            // Two devices can come for the first time together. The one that was too late finds what the other made.
            transaction.execute { findOrCreateOnce(person) }
        } catch (_: UserTakenException) {
            transaction.execute { findOrCreateOnce(person) }
        }
    }

    private fun findOrCreateOnce(person: ProviderPerson): User {
        findUserOf(person)?.let { return it }
        val email = person.email?.takeIf { person.isEmailVerified }
        val userWithEmail = email?.let(userService::findUserByLogin)
        if (userWithEmail != null && mayBeFoundByEmail(userWithEmail, person)) {
            addIdentity(userWithEmail.id, person)
            return userWithEmail
        }
        if (!properties.signUp && person.isInUsersGroup != true) {
            return findUserOf(person) ?: throw NoUserException()
        }
        // Another device of the same person can have been saved since we looked. Then this is the user it made, and not
        // somebody else's.
        if (person.isInUsersGroup == true && looksLikeSomebody(person)) {
            return findUserOf(person) ?: throw NoUserException(ANOTHER_USER_MAY_BE_THEIRS)
        }
        val user =
            userService.saveNewUser(
                userService.prepareNewUser(
                    NewUser(
                        username = findFreeName(person),
                        // Without an email that already belongs to somebody: this is then another user.
                        email = email.takeIf { userWithEmail == null },
                    ),
                ),
            )
        addIdentity(user.id, person)
        return user
    }

    private fun findUserOf(person: ProviderPerson): User? {
        val identity = identityService.findIdentity(person.issuer, person.subject) ?: return null
        val user = userService.findUser(identity.userId) ?: return null
        if (user.isDisabled) {
            throw NoUserException()
        }
        return user
    }

    private fun mayBeFoundByEmail(
        user: User,
        person: ProviderPerson,
    ): Boolean =
        user.isEmailTrusted &&
            !user.isAdministrator &&
            !user.isDisabled &&
            !identityService.isKnownAt(person.issuer, user.id)

    /**
     * A user with the same email, verified or not, as this only keeps somebody out. Or with the same name, if this
     * provider doesn't know that user yet: with another person of the provider on it, the name is only the same by
     * chance.
     */
    private fun looksLikeSomebody(person: ProviderPerson): Boolean {
        if (person.email?.let(userService::findUserByLogin) != null) {
            return true
        }
        val userWithName = findUsernameOf(person)?.let(userService::findUserByLogin) ?: return false
        return !identityService.isKnownAt(person.issuer, userWithName.id)
    }

    /** Asked for by the user, who is signed in. */
    @Transactional
    fun linkPerson(
        userId: String,
        person: ProviderPerson,
    ) {
        if (person.isInUsersGroup == false) {
            throw NotInGroupException()
        }
        val identity = identityService.findIdentity(person.issuer, person.subject)
        if (identity == null) {
            addIdentity(userId, person)
        } else if (identity.userId != userId) {
            throw PersonTakenException()
        }
    }

    /** Asked for by the user, who has to have another way in. */
    @Transactional
    fun unlinkIdentity(
        userId: String,
        identityId: String,
    ) {
        userService.waitForTurn(userId)
        val identities = identityService.findIdentities(userId)
        val identity = identities.find { it.id == identityId } ?: throw IdentityNotFoundException()
        if (membershipService.isDecidedBy(identity.issuer)) {
            throw ProviderDecidesException()
        }
        if (identities.size == 1 && !userService.getUser(userId).hasPassword) {
            throw LastWayInException()
        }
        rememberPeople(userId)
        identityService.removeIdentity(identity)
    }

    /**
     * By an administrator, when somebody's account at the provider was made again: it is then another person to us, and
     * the old one is in the way. All sessions end, as nothing says any more that the user is in the group. With their
     * email on the user, the next sign-in finds it.
     */
    @Transactional
    fun forgetIdentities(userId: String): User {
        userService.waitForTurn(userId)
        val user = userService.getUser(userId)
        // An administrator is never found by email, so this could leave the server without anybody to look after it.
        if (user.isAdministrator && !user.hasPassword) {
            throw LastWayInException()
        }
        rememberPeople(userId)
        identityService.removeIdentities(userId)
        sessionService.endSessions(userId)
        return user
    }

    /** Before a person is no longer tied to the user. They are the same person all the same. */
    private fun rememberPeople(userId: String) {
        backofficeSessionService.endSessionsOfUser(userId)
        identityService.rememberIdentities(userId)
    }

    private fun addIdentity(
        userId: String,
        person: ProviderPerson,
    ) = identityService.addIdentity(
        userId = userId,
        issuer = person.issuer,
        subject = person.subject,
        provider = person.provider,
        email = person.email,
        picture = person.picture?.address,
    )

    private fun findUsernameOf(person: ProviderPerson): String? =
        findUsernameFor(person.name ?: person.email?.substringBefore('@').orEmpty())

    /** The username that somebody with this name at the provider would get. Null if there is nothing left of it. */
    fun findUsernameFor(name: String): String? =
        name
            .filter { it.isLetterOrDigit() || it in "._-" }
            .take(LONGEST_NAME)
            .takeIf { it.matches(UserService.USERNAME) }

    private fun findFreeName(person: ProviderPerson): String {
        val name = findUsernameOf(person) ?: NAME_OF_THE_NAMELESS
        return (1..MOST_NAMES_TO_TRY)
            .asSequence()
            .map { if (it == 1) name else "$name$it" }
            .first { userService.findUserByLogin(it) == null }
    }

    private companion object {

        const val ANOTHER_USER_MAY_BE_THEIRS =
            "There is a user here that may be yours, but this provider isn't added to it. Sign in with its password " +
                "and add it, or ask the administrator"
    }
}

class NoUserException(
    detail: String = "There is no user for you on this server. Ask its administrator",
) : ErrorCodeException(detail, NO_USER, HttpStatus.FORBIDDEN)

class NotInGroupException :
    ErrorCodeException(
        "You don't have access to this server. Ask the one who runs it",
        NOT_IN_GROUP,
        HttpStatus.FORBIDDEN,
    )

class PersonTakenException : ErrorCodeException("Another user signs in with that", TAKEN, HttpStatus.CONFLICT)

class IdentityNotFoundException :
    ErrorCodeException("There is no such provider on this user", NOT_FOUND, HttpStatus.NOT_FOUND)

class ProviderDecidesException :
    ErrorCodeException(
        "This provider decides whether you may use the server",
        PROVIDER_DECIDES,
        HttpStatus.CONFLICT,
    )

class LastWayInException : ErrorCodeException("Set a password first", LAST_WAY_IN, HttpStatus.CONFLICT)
