package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.attemptlimit.AttemptLimit
import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.exceptions.ErrorCode.BAD_CODE
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.key.SealedTokens
import dk.frankbille.kortopia.server.key.Secret
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.BackofficeSignInProblem
import dk.frankbille.kortopia.server.session.ProfilePicture
import dk.frankbille.kortopia.server.session.ProviderPerson
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.user.IdentityService
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import java.net.URI
import java.net.URLEncoder

private val SHA_256_AS_BASE64URL = Regex("[A-Za-z0-9_-]{43}")
private val LENGTHS_OF_APP_STATE = 16..200
private const val ACCESS_DENIED = "access_denied"

/**
 * Signing in with OpenID Connect. The browser goes app -> server -> provider -> server -> app, and the app gets a code
 * that is good for one use, for two minutes, and only together with the verifier it kept. All that is known about
 * providers is in the settings.
 *
 * What protects each step: `state` (the answer belongs to an attempt we began), a cookie (it is the same browser), PKCE
 * towards the provider, `nonce` (the token was made for this attempt), an address of its own for each provider (an
 * answer can't come from another one), and PKCE again towards the app.
 *
 * The backoffice uses the same client at the provider, and so the same address to come back to. What was begun for one
 * can't be finished as the other: the attempt says which it is, each has its own cookie, and an attempt for the
 * backoffice never gets a code that the app's [finishSignIn] could take. It ends with the backoffice's own cookie in the
 * same browser instead.
 */
@Service
class ProviderSignInService(
    private val providerClient: ProviderClient,
    private val metadataCache: ProviderMetadataCache,
    private val providerGroupService: ProviderGroupService,
    private val signInAttemptService: SignInAttemptService,
    private val identityService: IdentityService,
    private val backofficeSessionService: BackofficeSessionService,
    private val attemptLimitService: AttemptLimitService,
    private val properties: KortopiaProperties,
) {

    /** @param appChallenge the checksum of a verifier that the app shows in the end */
    fun startSignIn(
        providerId: String,
        appChallenge: String,
        appState: String,
        clientAddress: String,
    ): SignInStart {
        if (!appChallenge.matches(SHA_256_AS_BASE64URL)) {
            throw InvalidInputException("The challenge must be a SHA-256 as base64url")
        }
        if (appState.length !in LENGTHS_OF_APP_STATE) {
            throw InvalidInputException("The state must have 16 to 200 characters")
        }
        attemptLimitService.beginAttempt(AttemptLimit.ofProviderSignInsFrom(clientAddress))
        return start(providerId, appChallenge, appState, isForBackoffice = false)
    }

    fun startBackofficeSignIn(providerId: String): SignInStart {
        if (providerId !in properties.backofficeProviders) {
            throw ProviderNotFoundException()
        }
        return start(providerId, appChallenge = "", appState = "", isForBackoffice = true)
    }

    private fun start(
        providerId: String,
        appChallenge: String,
        appState: String,
        isForBackoffice: Boolean,
    ): SignInStart {
        val prepared = providerClient.prepareSignIn(providerId, appChallenge, appState, isForBackoffice)
        signInAttemptService.saveNewAttempt(prepared.attempt)
        return SignInStart(prepared.address, prepared.attempt.browser)
    }

    /**
     * The provider has sent the user back.
     *
     * @param appBrowser from the cookie of a sign-in that was begun for the app
     * @param backofficeBrowser the same for the backoffice
     */
    fun handleAnswer(
        providerId: String,
        answer: ProviderAnswer,
        appBrowser: String?,
        backofficeBrowser: String?,
    ): SignInDestination {
        metadataCache.getProvider(providerId)
        val attempt =
            answer.state
                ?.let { signInAttemptService.findAttempt(providerId, it) }
                ?: throw UnknownSignInException()
        val browser = if (attempt.isForBackoffice) backofficeBrowser else appBrowser
        if (browser == null || !Keys.isSame(Keys.hash(browser), attempt.browserHash)) {
            throw UnknownSignInException()
        }
        return if (attempt.isForBackoffice) {
            finishInBackoffice(attempt, answer)
        } else {
            SignInDestination.App(returnToApp(attempt, answer))
        }
    }

    private fun returnToApp(
        attempt: SignInAttempt,
        answer: ProviderAnswer,
    ): URI {
        val code = answer.code
        val isFromOtherIssuer = answer.issuer != null && !providerClient.isIssuerOf(attempt.provider, answer.issuer)
        if (code == null || answer.error != null || isFromOtherIssuer) {
            signInAttemptService.removeAttempt(attempt)
            return createAppAddress("error", if (answer.error == ACCESS_DENIED) "cancelled" else "failed", attempt)
        }
        val person =
            providerClient
                .findPerson(attempt, code)
                ?.let(::applyStatement)
                ?.person
                ?.let(::withTokenOnlyIfItIsUseful)
        if (person == null || lacksToken(person)) {
            signInAttemptService.removeAttempt(attempt)
            return createAppAddress("error", "failed", attempt)
        }
        val codeForApp = signInAttemptService.savePerson(attempt, person) ?: throw UnknownSignInException()
        return createAppAddress("code", codeForApp, attempt)
    }

    /** What was said just now counts for a user who is here already, whatever they came for. */
    private fun applyStatement(statement: ProviderStatement): ProviderStatement {
        val person = statement.person
        person.picture?.let { identityService.changePicture(person.issuer, person.subject, it.address) }
        return providerGroupService.applyGroups(statement)
    }

    private fun withTokenOnlyIfItIsUseful(person: ProviderPerson): ProviderPerson {
        val token = person.refreshToken ?: return person
        val isAskedAgain = providerClient.givesRefreshTokens(person.provider)
        if (isAskedAgain && person.isInUsersGroup == true) {
            return person
        }
        if (isAskedAgain) {
            providerClient.revoke(person.provider, token)
        }
        return person.copy(refreshToken = null)
    }

    /**
     * The address passed through the person's own browser, where they can take the scope out of it. Nobody could then be
     * asked whether they may go on.
     */
    private fun lacksToken(person: ProviderPerson): Boolean {
        val lacksToken =
            person.isInUsersGroup == true &&
                person.refreshToken == null &&
                providerClient.givesRefreshTokens(person.provider) &&
                identityService.hasGivenRefreshTokens(person.issuer)
        if (lacksToken) {
            log.warn(
                "{} gave no refresh token this time, so somebody couldn't sign in. Does the client still have the " +
                    "scope '{}'?",
                person.provider,
                ProviderClient.OFFLINE_ACCESS,
            )
        }
        return lacksToken
    }

    private fun finishInBackoffice(
        attempt: SignInAttempt,
        answer: ProviderAnswer,
    ): SignInDestination {
        // Used up before anything else, so that it can't be used twice at the same time.
        if (!signInAttemptService.removeAttempt(attempt)) {
            throw UnknownSignInException()
        }
        if (answer.code == null || answer.error != null) {
            val isCancelled = answer.error == ACCESS_DENIED
            return SignInDestination.BackofficeSignIn(
                if (isCancelled) BackofficeSignInProblem.CANCELLED else BackofficeSignInProblem.FAILED,
            )
        }
        val administratorsGroup =
            properties.backofficeProviders[attempt.provider]?.adminsGroup
                ?: return SignInDestination.BackofficeSignIn(BackofficeSignInProblem.FAILED)
        val statement =
            providerClient
                .findPerson(attempt, answer.code, answer.issuer)
                ?.let(::applyStatement)
                ?: return SignInDestination.BackofficeSignIn(BackofficeSignInProblem.FAILED)
        return when {
            statement.groups == null -> {
                SignInDestination.BackofficeSignIn(BackofficeSignInProblem.NO_GROUPS)
            }

            administratorsGroup !in statement.groups -> {
                SignInDestination.BackofficeSignIn(BackofficeSignInProblem.NOT_ADMINISTRATOR)
            }

            else -> {
                val key = backofficeSessionService.beginSession(statement.person, administratorsGroup)
                SignInDestination.Backoffice(key)
            }
        }
    }

    /** The code is used up by the first try, right or wrong. */
    fun finishSignIn(
        code: String,
        verifier: String,
    ): ProviderPerson {
        val attempt = signInAttemptService.takeFinishedAttempt(code) ?: throw BadCodeException()
        // hash() is what PKCE's S256 is.
        if (!Keys.isSame(Keys.hash(verifier), attempt.appChallenge)) {
            throw BadCodeException()
        }
        val refreshToken =
            attempt.refreshToken
                ?.let { SealedTokens.open(it, SealedTokens.deriveKey(code), attempt.stateHash) }
                ?.let { Secret(String(it)) }
        return ProviderPerson(
            provider = attempt.provider,
            issuer = attempt.issuer!!,
            subject = attempt.subject!!,
            email = attempt.email,
            isEmailVerified = attempt.isEmailVerified == true,
            name = attempt.preferredName,
            isInUsersGroup = attempt.isInUsersGroup,
            refreshToken = refreshToken,
            picture = ProfilePicture.of(attempt.picture),
        )
    }

    /** Always the address in the settings, never one from the request. */
    private fun createAppAddress(
        name: String,
        value: String,
        attempt: SignInAttempt,
    ): URI {
        val separator = if ('?' in properties.appRedirect) "&" else "?"
        return URI("${properties.appRedirect}$separator$name=${encode(value)}&state=${encode(attempt.appState)}")
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    private companion object {

        val log = LoggerFactory.getLogger(ProviderSignInService::class.java)!!
    }
}

class UnknownSignInException :
    InvalidInputException("This sign-in wasn't begun here, or it took too long. Begin again in the app")

class BadCodeException :
    ErrorCodeException("The code is wrong, used or too old. Begin again", BAD_CODE, HttpStatus.BAD_REQUEST)
