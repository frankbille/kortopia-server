package dk.frankbille.kortopia.server.signin

import dk.frankbille.kortopia.server.account.AccountService
import dk.frankbille.kortopia.server.attemptlimit.AttemptLimit
import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.exceptions.ErrorCode.SIGN_UP_OFF
import dk.frankbille.kortopia.server.exceptions.ErrorCode.WRONG_LOGIN
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.password.PasswordRules
import dk.frankbille.kortopia.server.password.PasswordService
import dk.frankbille.kortopia.server.provider.MembershipCheckService
import dk.frankbille.kortopia.server.provider.ProviderSignInService
import dk.frankbille.kortopia.server.provider.ProviderUserService
import dk.frankbille.kortopia.server.session.ProviderPerson
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.session.SignedInUser
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.user.NewUser
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

private const val LONGEST_LOGIN = 254
private const val LONGEST_DEVICE = 100

/** Into the app and out again. The ways through a provider begin in [ProviderSignInService], and end here. */
@Service
class SignInService(
    private val userService: UserService,
    private val accountService: AccountService,
    private val sessionService: SessionService,
    private val passwordService: PasswordService,
    private val providerSignInService: ProviderSignInService,
    private val providerUserService: ProviderUserService,
    private val membershipCheckService: MembershipCheckService,
    private val attemptLimitService: AttemptLimitService,
    private val properties: KortopiaProperties,
) {

    fun signIn(
        input: SignInInput,
        clientAddress: String,
    ): BegunSession {
        if (input.login.length > LONGEST_LOGIN || input.password.length > PasswordRules.LONGEST) {
            throw WrongLoginException()
        }
        checkDevice(input.device)
        val loginKey = User.keyOf(input.login)
        val limits = attemptLimitService.findSignInLimits(loginKey, clientAddress)
        attemptLimitService.beginAttempt(limits)
        val user = userService.findUserByLogin(input.login)
        // Also without a user, so that it takes as long.
        val isPasswordRight = passwordService.matches(input.password, user?.passwordHash)
        if (user == null || !isPasswordRight || user.isDisabled) {
            throw WrongLoginException()
        }
        attemptLimitService.rememberSignIn(loginKey, clientAddress, limits)
        return beginSession(user, input.device)
    }

    fun signUp(
        input: SignUpInput,
        clientAddress: String,
    ): BegunSession {
        if (!properties.signUp) {
            throw SignUpOffException()
        }
        checkDevice(input.device)
        attemptLimitService.beginAttempt(AttemptLimit.ofSignUpsFrom(clientAddress))
        val user =
            userService.saveNewUser(
                userService.prepareNewUser(
                    NewUser(
                        username = input.username,
                        email = input.email,
                        password = input.password,
                    ),
                ),
            )
        return beginSession(user, input.device)
    }

    fun finishProviderSignIn(
        input: FinishProviderSignInInput,
        clientAddress: String,
    ): BegunSession {
        checkDevice(input.device)
        attemptLimitService.beginAttempt(AttemptLimit.ofProviderSignInsFrom(clientAddress))
        val person = providerSignInService.finishSignIn(input.code, input.verifier)
        try {
            return beginSession(providerUserService.findOrCreateUser(person), input.device, person)
        } catch (exception: Exception) {
            person.refreshToken?.let { membershipCheckService.giveBack(person.provider, it) }
            throw exception
        }
    }

    private fun beginSession(
        user: User,
        device: String,
        person: ProviderPerson? = null,
    ): BegunSession {
        val sessionKey = sessionService.beginSession(user, device, person) ?: throw WrongLoginException()
        return BegunSession(sessionKey, accountService.getAccount(user))
    }

    fun renewKey(
        signedInUser: SignedInUser,
        key: String,
    ): BegunSession {
        val sessionKey = sessionService.renewKey(signedInUser, key)
        return BegunSession(sessionKey, accountService.getAccount(signedInUser))
    }

    fun signOut(
        signedInUser: SignedInUser,
        key: String,
    ) {
        accountService.signOut(signedInUser, key)
    }

    /** Not in the class for the input, as other things are looked at before it. */
    private fun checkDevice(device: String) {
        if (device.isBlank() || device.length > LONGEST_DEVICE) {
            throw InvalidInputException("The device needs a name of at most 100 characters")
        }
    }
}

/** One answer for everything, so that it doesn't tell which users there are. */
class WrongLoginException :
    ErrorCodeException("The username or the password is wrong", WRONG_LOGIN, HttpStatus.UNAUTHORIZED)

class SignUpOffException :
    ErrorCodeException("An administrator has to make a user for you", SIGN_UP_OFF, HttpStatus.FORBIDDEN)
