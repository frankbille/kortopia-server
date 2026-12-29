package dk.frankbille.kortopia.server.account

import dk.frankbille.kortopia.server.attemptlimit.AttemptLimit
import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_FOUND
import dk.frankbille.kortopia.server.exceptions.ErrorCode.SIGN_IN_AGAIN
import dk.frankbille.kortopia.server.exceptions.ErrorCode.WRONG_PASSWORD
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.NotSignedInException
import dk.frankbille.kortopia.server.password.PasswordRules
import dk.frankbille.kortopia.server.password.PasswordService
import dk.frankbille.kortopia.server.provider.MembershipCheckService
import dk.frankbille.kortopia.server.provider.ProviderSignInService
import dk.frankbille.kortopia.server.provider.ProviderUserService
import dk.frankbille.kortopia.server.session.SessionInfo
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.session.SignedInUser
import dk.frankbille.kortopia.server.user.IdentityService
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionOperations
import java.time.Clock
import java.time.Duration

/** Without a password: so long after signing in can somebody do what can't be undone. */
private val TIME_TO_BE_TRUSTED = Duration.ofMinutes(10)

/** What users can do with their own user. */
@Service
class AccountService(
    private val userService: UserService,
    private val userDeletionService: UserDeletionService,
    private val identityService: IdentityService,
    private val sessionService: SessionService,
    private val providerSignInService: ProviderSignInService,
    private val providerUserService: ProviderUserService,
    private val membershipCheckService: MembershipCheckService,
    private val passwordService: PasswordService,
    private val attemptLimitService: AttemptLimitService,
    private val transaction: TransactionOperations,
    private val clock: Clock,
) {

    fun getAccount(user: User): Account = Account(user, identityService.findIdentities(user.id))

    fun getAccount(signedInUser: SignedInUser): Account =
        getAccount(userService.findUser(signedInUser.userId) ?: throw NotSignedInException())

    /** The session it is done in goes on, all others end. */
    fun changePassword(
        signedInUser: SignedInUser,
        input: ChangePasswordInput,
    ) {
        val user = confirmWhoItIs(signedInUser, input.current)
        val passwordHash = userService.hashNewPassword(input.new, user.username)
        transaction.executeWithoutResult {
            userService.changePasswordHash(user.id, passwordHash)
            sessionService.endOtherSessions(user.id, signedInUser.sessionId)
        }
    }

    fun findSessions(signedInUser: SignedInUser): List<SessionInfo> = sessionService.findSessions(signedInUser.userId)

    fun endOtherSessions(signedInUser: SignedInUser) =
        sessionService.endOtherSessions(signedInUser.userId, signedInUser.sessionId)

    fun endSession(
        signedInUser: SignedInUser,
        key: String,
        sessionId: String,
    ) {
        val hasEnded =
            if (sessionId == signedInUser.sessionId) {
                signOut(signedInUser, key)
            } else {
                sessionService.endSession(signedInUser.userId, sessionId)
            }
        if (!hasEnded) {
            throw SessionNotFoundException()
        }
    }

    /** False if the session had ended already. */
    fun signOut(
        signedInUser: SignedInUser,
        key: String,
    ): Boolean =
        membershipCheckService.endOwnSession(signedInUser, key) {
            sessionService.endSession(signedInUser.userId, signedInUser.sessionId)
        }

    fun addIdentity(
        signedInUser: SignedInUser,
        key: String,
        input: AddIdentityInput,
        clientAddress: String,
    ): Account {
        attemptLimitService.beginAttempt(AttemptLimit.ofProviderSignInsFrom(clientAddress))
        // A new way in outlives this session.
        confirmWhoItIs(signedInUser, input.password)
        val person = providerSignInService.finishSignIn(input.code, input.verifier)
        var isTokenKept = false
        try {
            providerUserService.linkPerson(signedInUser.userId, person)
            isTokenKept = sessionService.addToken(signedInUser, key, person)
        } finally {
            if (!isTokenKept) {
                person.refreshToken?.let { membershipCheckService.giveBack(person.provider, it) }
            }
        }
        return getAccount(signedInUser)
    }

    fun removeIdentity(
        signedInUser: SignedInUser,
        identityId: String,
    ) = providerUserService.unlinkIdentity(signedInUser.userId, identityId)

    fun deleteAccount(
        signedInUser: SignedInUser,
        key: String,
        input: DeleteAccountInput,
    ) {
        val user = confirmWhoItIs(signedInUser, input.password)
        membershipCheckService.endOwnSession(signedInUser, key) { userDeletionService.deleteUser(user.id) }
    }

    /**
     * A phone that was left unlocked must not be enough for what can't be undone, or gives somebody a way in for good.
     */
    private fun confirmWhoItIs(
        signedInUser: SignedInUser,
        password: String?,
    ): User {
        val user = userService.getUser(signedInUser.userId)
        if (!user.hasPassword) {
            if (clock.millis() - signedInUser.signedInAt > TIME_TO_BE_TRUSTED.toMillis()) {
                throw SignInAgainException()
            }
            return user
        }
        val limit = AttemptLimit.ofPasswordsOf(user.id)
        attemptLimitService.beginAttempt(limit)
        val isRight =
            password != null &&
                password.length <= PasswordRules.LONGEST &&
                passwordService.matches(password, user.passwordHash)
        if (!isRight) {
            throw WrongPasswordException()
        }
        attemptLimitService.giveBackAttempt(limit)
        return user
    }
}

class SessionNotFoundException : ErrorCodeException("There is no such session", NOT_FOUND, HttpStatus.NOT_FOUND)

class SignInAgainException : ErrorCodeException("Sign in again first", SIGN_IN_AGAIN, HttpStatus.FORBIDDEN)

class WrongPasswordException : ErrorCodeException("The password is wrong", WRONG_PASSWORD, HttpStatus.FORBIDDEN)
