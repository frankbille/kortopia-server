package dk.frankbille.kortopia.server.provider

import com.nimbusds.jwt.JWTParser
import com.nimbusds.oauth2.sdk.AuthorizationCode
import com.nimbusds.oauth2.sdk.AuthorizationCodeGrant
import com.nimbusds.oauth2.sdk.AuthorizationGrant
import com.nimbusds.oauth2.sdk.RefreshTokenGrant
import com.nimbusds.oauth2.sdk.ResponseType
import com.nimbusds.oauth2.sdk.Scope
import com.nimbusds.oauth2.sdk.TokenRequest
import com.nimbusds.oauth2.sdk.TokenRevocationRequest
import com.nimbusds.oauth2.sdk.auth.ClientAuthentication
import com.nimbusds.oauth2.sdk.auth.ClientAuthenticationMethod
import com.nimbusds.oauth2.sdk.auth.ClientSecretBasic
import com.nimbusds.oauth2.sdk.auth.ClientSecretPost
import com.nimbusds.oauth2.sdk.http.HTTPRequest
import com.nimbusds.oauth2.sdk.id.ClientID
import com.nimbusds.oauth2.sdk.id.State
import com.nimbusds.oauth2.sdk.pkce.CodeChallengeMethod
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier
import com.nimbusds.oauth2.sdk.token.BearerAccessToken
import com.nimbusds.oauth2.sdk.token.RefreshToken
import com.nimbusds.openid.connect.sdk.AuthenticationRequest
import com.nimbusds.openid.connect.sdk.Nonce
import com.nimbusds.openid.connect.sdk.OIDCTokenResponseParser
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.key.Secret
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.net.URI
import com.nimbusds.oauth2.sdk.auth.Secret as ClientSecret

private const val STATUS_OK = 200
private const val LONGEST_TOKEN = 8000
private const val LONGEST_REASON = 200
private const val LONGEST_ERROR = 60
private const val ACCESS_DENIED = "access_denied"

/**
 * The token is over, or the person was turned off (`invalid_grant`), or may not use this any more (`access_denied`).
 * All else is trouble.
 */
private val CLEAR_REFUSALS = setOf("invalid_grant", ACCESS_DENIED)
private val STATUSES_OF_A_REFUSAL = 400..499

/** Talks to the providers with OpenID Connect. What an answer means for us is decided by those who ask. */
@Component
class ProviderClient(
    private val properties: KortopiaProperties,
    private val metadataCache: ProviderMetadataCache,
    private val tokenReader: ProviderTokenReader,
) {

    /** What the browser is sent to the provider with, and what has to be remembered about it. */
    fun prepareSignIn(
        providerId: String,
        appChallenge: String,
        appState: String,
        isForBackoffice: Boolean,
    ): PreparedSignIn {
        val provider = metadataCache.getProvider(providerId)
        val metadata = metadataCache.getMetadata(providerId)
        val state = Keys.create()
        val nonce = Nonce()
        val verifier = CodeVerifier()
        val scope = Scope("openid", "email", "profile")
        if (provider.asksForGroups) {
            scope.add(provider.groupsScopeOrDefault)
        }
        if (!isForBackoffice && givesRefreshTokens(providerId)) {
            scope.add(OFFLINE_ACCESS)
        }
        val address =
            AuthenticationRequest
                .Builder(ResponseType.CODE, scope, ClientID(provider.clientId), callbackOf(providerId))
                .endpointURI(metadata.authorizationEndpointURI)
                .state(State(state))
                .nonce(nonce)
                .codeChallenge(verifier, CodeChallengeMethod.S256)
                .build()
                .toURI()
        return PreparedSignIn(
            address = address,
            attempt =
                NewSignInAttempt(
                    provider = providerId,
                    state = state,
                    nonce = nonce.value,
                    verifier = verifier.value,
                    browser = Keys.create(),
                    appChallenge = appChallenge,
                    appState = appState,
                    isForBackoffice = isForBackoffice,
                ),
        )
    }

    /**
     * Is the provider asked again while the app is in use? Only where its group decides, and if it says that it knows
     * how: not all do.
     */
    fun givesRefreshTokens(providerId: String): Boolean =
        metadataCache.getProvider(providerId).usersGroup.isNotBlank() &&
            metadataCache.getMetadata(providerId).scopes?.contains(OFFLINE_ACCESS) == true

    fun isIssuerOf(
        providerId: String,
        issuer: String,
    ): Boolean = issuer == metadataCache.getMetadata(providerId).issuer.value

    /**
     * Swaps the provider's code for who somebody is. Null if the provider's answer isn't right. The reason is for
     * whoever runs the server: it names no person, and never the code or the token.
     */
    fun findPerson(
        attempt: SignInAttempt,
        code: String,
        issuer: String? = null,
    ): ProviderStatement? =
        try {
            check(issuer == null || isIssuerOf(attempt.provider, issuer)) { "the answer is from another issuer" }
            askForPerson(attempt, code)
        } catch (exception: Exception) {
            val reason = exception.javaClass.simpleName + ": " + exception.message?.take(LONGEST_REASON)
            log.warn("Signing in with {} failed: {}", attempt.provider, reason)
            null
        }

    /**
     * Swaps the provider's code for a token, and checks it: signature, issuer, that it is for us, its time and the
     * nonce.
     */
    private fun askForPerson(
        attempt: SignInAttempt,
        code: String,
    ): ProviderStatement {
        val providerId = attempt.provider
        val grant =
            AuthorizationCodeGrant(
                AuthorizationCode(code),
                callbackOf(providerId),
                CodeVerifier(attempt.verifier),
            )
        val answer = OIDCTokenResponseParser.parse(createTokenRequest(providerId, grant).sendWithLimits())
        check(answer.indicatesSuccess()) {
            "the provider refused the code: ${answer.toErrorResponse().errorObject?.code}"
        }
        val tokens = answer.toSuccessResponse().tokens.toOIDCTokens()
        val idToken = checkNotNull(tokens.idToken) { "no ID token" }
        val statement = tokenReader.readIdToken(providerId, idToken, Nonce(attempt.nonce), tokens.accessToken)
        val refreshToken =
            tokens.refreshToken
                ?.value
                ?.takeIf { it.length <= LONGEST_TOKEN }
                ?.let(::Secret)
        return ProviderStatement(statement.person.copy(refreshToken = refreshToken), statement.groups)
    }

    /**
     * Asks the provider about somebody who is signed in, with the token it gave. The groups come with the answer. The
     * old token may be used up afterwards, so what comes back must be kept.
     */
    fun refresh(
        providerId: String,
        issuer: String,
        subject: String,
        token: Secret,
    ): RefreshAnswer {
        val provider =
            properties.providers[providerId]
                ?.takeIf { it.issuer == issuer && it.usersGroup.isNotBlank() }
                ?: return RefreshAnswer.Unavailable
        val body =
            try {
                val grant = RefreshTokenGrant(RefreshToken(token.value))
                val answer = createTokenRequest(providerId, grant).sendWithLimits()
                val body = answer.bodyAsJSONObject
                if (answer.statusCode != STATUS_OK) {
                    return readRefusal(providerId, answer.statusCode, body["error"] as? String)
                }
                body
            } catch (exception: Exception) {
                // No text from the answer: there can be a token in it.
                log.warn(
                    "{} can't be asked now whether somebody may go on: {}",
                    providerId,
                    exception.javaClass.simpleName,
                )
                return RefreshAnswer.Unavailable
            }
        val nextToken =
            (body["refresh_token"] as? String)
                ?.takeIf { it.isNotBlank() && it != token.value }
                ?.let(::Secret)
        val statement = readStatement(providerId, subject, body)
        val groups = statement?.groups
        return RefreshAnswer.Answered(
            isInUsersGroup = groups?.contains(provider.usersGroup),
            isInAdministratorsGroup =
                if (provider.adminsGroup.isBlank()) null else groups?.contains(provider.adminsGroup),
            nextToken = nextToken,
            picture = statement?.person?.picture,
        )
    }

    private fun readRefusal(
        providerId: String,
        status: Int,
        error: String?,
    ): RefreshAnswer {
        if (status in STATUSES_OF_A_REFUSAL && error in CLEAR_REFUSALS) {
            return RefreshAnswer.Refused(isAboutPerson = error == ACCESS_DENIED)
        }
        log.warn(
            "{} can't say now whether somebody may go on: {} {}",
            providerId,
            status,
            error?.withoutControlCharacters()?.take(LONGEST_ERROR),
        )
        return RefreshAnswer.Unavailable
    }

    /** The same checks as when they signed in. It has no nonce, as nobody was sent to the provider. */
    private fun readStatement(
        providerId: String,
        subject: String,
        body: Map<String, Any?>,
    ): ProviderStatement? =
        try {
            val accessToken = BearerAccessToken(body["access_token"] as String)
            val statement =
                (body["id_token"] as? String)
                    ?.let { tokenReader.readIdToken(providerId, JWTParser.parse(it), null, accessToken) }
                    ?: tokenReader.readUserInfo(providerId, accessToken)
            check(statement != null && statement.person.subject == subject) { "the answer is about somebody else" }
            if (statement.groups == null) {
                log.warn("{} said nothing about groups when it was asked again", providerId)
            }
            statement
        } catch (exception: Exception) {
            log.warn(
                "The answer from {} about somebody who is signed in isn't right: {}",
                providerId,
                exception.javaClass.simpleName,
            )
            null
        }

    /**
     * Tells the provider that a token won't be used any more, if it wants to know. It matters little if it doesn't
     * work: nobody has the token.
     */
    fun revoke(
        providerId: String,
        token: Secret,
    ) {
        try {
            val provider = properties.providers[providerId] ?: return
            val address = metadataCache.getMetadata(providerId).revocationEndpointURI ?: return
            val refreshToken = RefreshToken(token.value)
            val request =
                createAuthentication(providerId)
                    ?.let { TokenRevocationRequest(address, it, refreshToken) }
                    ?: TokenRevocationRequest(address, ClientID(provider.clientId), refreshToken)
            val answer =
                request
                    .toHTTPRequest()
                    .withLimits()
                    .send()
            if (answer.statusCode != STATUS_OK) {
                log.warn("{} didn't take a token back: {}", providerId, answer.statusCode)
            }
        } catch (exception: Exception) {
            log.warn("{} couldn't be told that a token is over: {}", providerId, exception.javaClass.simpleName)
        }
    }

    private fun createTokenRequest(
        providerId: String,
        grant: AuthorizationGrant,
    ): TokenRequest {
        val address = metadataCache.getMetadata(providerId).tokenEndpointURI
        val builder =
            createAuthentication(providerId)
                ?.let { TokenRequest.Builder(address, it, grant) }
                ?: TokenRequest.Builder(address, ClientID(metadataCache.getProvider(providerId).clientId), grant)
        return builder.build()
    }

    /** Null for a client without a secret. */
    private fun createAuthentication(providerId: String): ClientAuthentication? {
        val provider = metadataCache.getProvider(providerId)
        if (provider.clientSecret.isBlank()) {
            return null
        }
        val clientId = ClientID(provider.clientId)
        val clientSecret = ClientSecret(provider.clientSecret)
        val methods = metadataCache.getMetadata(providerId).tokenEndpointAuthMethods
        val takesBasic = methods == null || ClientAuthenticationMethod.CLIENT_SECRET_BASIC in methods
        return if (takesBasic) ClientSecretBasic(clientId, clientSecret) else ClientSecretPost(clientId, clientSecret)
    }

    private fun callbackOf(providerId: String): URI =
        URI("${properties.publicUrl.trimEnd('/')}/api/v1/auth/oidc/$providerId/callback")

    private fun TokenRequest.sendWithLimits() =
        toHTTPRequest()
            .withLimits()
            .send()

    companion object {

        const val TIMEOUT_MILLISECONDS = 5000

        /**
         * Lets a token live longer than the browser's visit to the provider. The app's sign-in window forgets
         * everything when it closes.
         */
        const val OFFLINE_ACCESS = "offline_access"

        private val log = LoggerFactory.getLogger(ProviderClient::class.java)!!

        fun HTTPRequest.withLimits(): HTTPRequest {
            connectTimeout = TIMEOUT_MILLISECONDS
            readTimeout = TIMEOUT_MILLISECONDS
            followRedirects = false
            return this
        }
    }
}
