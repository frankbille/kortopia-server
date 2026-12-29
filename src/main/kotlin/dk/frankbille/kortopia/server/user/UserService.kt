package dk.frankbille.kortopia.server.user

import dk.frankbille.kortopia.server.exceptions.ErrorCode.BAD_PASSWORD
import dk.frankbille.kortopia.server.exceptions.ErrorCode.LAST_ADMINISTRATOR
import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_FOUND
import dk.frankbille.kortopia.server.exceptions.ErrorCode.TAKEN
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.password.PasswordRules
import dk.frankbille.kortopia.server.password.PasswordService
import dk.frankbille.kortopia.server.serverstate.ServerStateService
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.Pageable
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import java.text.Normalizer
import java.time.Clock
import java.util.UUID

private const val LONGEST_EMAIL = 254
private val EMAIL = Regex("""[^\s@\p{Cntrl}]{1,64}@[^\s@\p{Cntrl}]{1,189}""")

/** Users and the rules about them. Hashing a password is slow, so it is done before a transaction begins. */
@Service
class UserService(
    private val userRepository: UserRepository,
    private val userActivityRepository: UserActivityRepository,
    private val serverStateService: ServerStateService,
    private val passwordService: PasswordService,
    private val clock: Clock,
) {

    fun findUsers(): List<User> = userRepository.findAllByOrderByUsernameKeyAsc()

    fun findUsers(pageable: Pageable): List<User> = userRepository.findAllByOrderByUsernameKeyAsc(pageable)

    fun countUsers(): Long = userRepository.count()

    fun findUser(userId: String): User? = userRepository.findByIdOrNull(userId)

    fun getUser(userId: String): User = findUser(userId) ?: throw UserNotFoundException()

    /** An "@" can't be in a username, so one person's username can never be another one's email. */
    fun findUserByLogin(login: String): User? {
        val key = User.keyOf(login)
        return if ('@' in login) userRepository.findByEmailKey(key) else userRepository.findByUsernameKey(key)
    }

    /** Checks what was given and hashes the password. The user isn't saved until [saveNewUser]. */
    fun prepareNewUser(newUser: NewUser): User {
        val username = Normalizer.normalize(newUser.username, Normalizer.Form.NFKC)
        if (!username.matches(USERNAME)) {
            throw InvalidInputException("A username has 2 to 40 letters, digits, dots, dashes or underscores")
        }
        val email =
            newUser.email
                ?.trim()
                ?.ifEmpty { null }
                ?.also(::checkEmail)
        return User(
            id = UUID.randomUUID().toString(),
            username = username,
            email = email,
            isEmailTrusted = newUser.isEmailTrusted && email != null,
            passwordHash = newUser.password?.let { hashNewPassword(it, username) },
            isAdministrator = newUser.isAdministrator,
            createdAt = clock.millis(),
        )
    }

    @Transactional
    fun saveNewUser(user: User): User = saveUnlessTaken(user)

    /** Checks an email that an administrator wrote. Empty takes the email away. */
    fun checkNewEmail(email: String): String =
        email
            .trim()
            .also {
                if (it.isNotEmpty()) {
                    checkEmail(it)
                }
            }

    /** @param email as it comes from [checkNewEmail] */
    @Transactional(propagation = MANDATORY)
    fun changeEmail(
        user: User,
        email: String,
    ) {
        val newEmail = email.ifEmpty { null }
        if (newEmail != null && userRepository.existsByEmailKeyAndIdNot(User.keyOf(newEmail), user.id)) {
            throw UserTakenException()
        }
        user.changeEmail(newEmail)
    }

    /**
     * Writes what was changed now, and not when the transaction ends. Before the user's sessions are ended: somebody who
     * signs in meanwhile then waits, and sees the change. See [keepUnchanged].
     */
    @Transactional(propagation = MANDATORY)
    fun saveChangedUser(user: User): User = saveUnlessTaken(user)

    /** Hashes a password that is good enough. */
    fun hashNewPassword(
        password: String,
        username: String,
    ): String {
        checkNewPassword(password, username)
        return passwordService.hash(password)
    }

    fun checkNewPassword(
        password: String,
        username: String,
        shortest: Int = PasswordRules.SHORTEST,
    ) {
        PasswordRules
            .findProblem(password, username, shortest)
            ?.let { throw BadPasswordException(it) }
    }

    @Transactional
    fun changePasswordHash(
        userId: String,
        passwordHash: String,
    ) = userRepository.updatePasswordHash(userId, passwordHash)

    /** What belongs to the user changes one at a time. */
    @Transactional(propagation = MANDATORY)
    fun waitForTurn(userId: String) {
        userRepository.lock(userId)
    }

    /**
     * False if the [user] got another password, was turned off or was deleted since they were looked up. Else they stay
     * as they are until the transaction is over.
     */
    @Transactional(propagation = MANDATORY)
    fun keepUnchanged(user: User): Boolean = userRepository.lockIfUnchanged(user.id, user.passwordHash.orEmpty()) == 1

    @Transactional
    fun recordActivity(
        userId: String,
        activeAt: Long,
    ) = userActivityRepository.saveActivity(userId, activeAt)

    /** When the users last used the app. Without those that never did. */
    fun findLastActivity(userIds: Collection<String>): Map<String, Long> =
        userActivityRepository
            .findAllById(userIds)
            .associate { it.userId to it.activeAt }

    @Transactional(propagation = MANDATORY)
    fun deleteUser(userId: String) {
        if (userRepository.deleteUser(userId) == 0) {
            throw UserNotFoundException()
        }
    }

    /**
     * Before the user is turned off, deleted or no longer an administrator. Gives the user as they are now: two
     * administrators can't remove each other, as the second one waits here for the first.
     */
    @Transactional(propagation = MANDATORY)
    fun getUserWhoIsNotNeeded(userId: String): User {
        serverStateService.waitForTurn()
        val user = getUser(userId)
        findReasonToKeep(user)?.let { throw LastAdministratorException(it) }
        return user
    }

    /**
     * Why this user can't be turned off, be deleted or stop being an administrator. Null if they can.
     *
     * There has to be an administrator, and one with a password for as long as there is one: when the provider is away,
     * that is the only way in. The settings make a new one only when there are no users at all, so they don't help on a
     * server that is in use.
     */
    fun findReasonToKeep(user: User): String? {
        if (!user.isAdministrator || user.isDisabled) {
            return null
        }
        val others = userRepository.findOtherActiveAdministrators(user.id)
        return when {
            others.isEmpty() -> {
                "The server needs an administrator"
            }

            user.hasPassword && others.none { it.hasPassword } -> {
                "The server needs an administrator with a password: it is the way in when the provider is away"
            }

            else -> {
                null
            }
        }
    }

    private fun checkEmail(email: String) {
        if (email.length > LONGEST_EMAIL || !email.matches(EMAIL)) {
            throw InvalidInputException("That isn't an email address")
        }
    }

    /** Written at once, so that it is here that we hear of another one with the same name or email. */
    private fun saveUnlessTaken(user: User): User =
        try {
            userRepository.saveAndFlush(user)
        } catch (_: DataIntegrityViolationException) {
            throw UserTakenException()
        }

    companion object {

        val USERNAME = Regex("""[\p{L}\p{N}._-]{2,40}""")
    }
}

class UserNotFoundException : ErrorCodeException("There is no such user", NOT_FOUND, HttpStatus.NOT_FOUND)

class UserTakenException : ErrorCodeException("Another user has that username or email", TAKEN, HttpStatus.CONFLICT)

class BadPasswordException(
    problem: String,
) : ErrorCodeException(problem, BAD_PASSWORD, HttpStatus.BAD_REQUEST)

class LastAdministratorException(
    reason: String,
) : ErrorCodeException(reason, LAST_ADMINISTRATOR, HttpStatus.CONFLICT)
