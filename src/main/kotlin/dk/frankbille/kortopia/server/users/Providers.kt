package dk.frankbille.kortopia.server.users

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jwt.JWT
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
import com.nimbusds.oauth2.sdk.auth.Secret as ClientSecret
import com.nimbusds.oauth2.sdk.http.HTTPRequest
import com.nimbusds.oauth2.sdk.id.ClientID
import com.nimbusds.oauth2.sdk.id.Issuer
import com.nimbusds.oauth2.sdk.id.State
import com.nimbusds.oauth2.sdk.pkce.CodeChallengeMethod
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier
import com.nimbusds.oauth2.sdk.token.AccessToken
import com.nimbusds.oauth2.sdk.token.BearerAccessToken
import com.nimbusds.oauth2.sdk.token.RefreshToken
import com.nimbusds.openid.connect.sdk.AuthenticationRequest
import com.nimbusds.openid.connect.sdk.Nonce
import com.nimbusds.openid.connect.sdk.OIDCTokenResponseParser
import com.nimbusds.openid.connect.sdk.UserInfoRequest
import com.nimbusds.openid.connect.sdk.UserInfoResponse
import com.nimbusds.openid.connect.sdk.op.OIDCProviderMetadata
import com.nimbusds.openid.connect.sdk.validators.IDTokenValidator
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.invalid
import dk.frankbille.kortopia.server.web.notFound
import org.slf4j.LoggerFactory
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.net.URI
import java.net.URLEncoder
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Who somebody is, according to a provider that has been asked.
 *
 * @property inUsersGroup may they use the app? Null when no group decides that
 * @property refresh what the provider can be asked with later. Only when a group decides, and only for the app
 */
data class Person(
    val provider: String, val issuer: String, val subject: String, val email: String?, val emailVerified: Boolean, val name: String?,
    val inUsersGroup: Boolean? = null, val refresh: Secret? = null,
)

/** What came of asking a provider again. */
sealed interface Again {
    /** The person may not go on. [everywhere]: that is about the person, and not only about this token. */
    class No(val everywhere: Boolean) : Again

    /**
     * @property inUsersGroup null if the answer didn't make sense or had no groups in it: it is then neither a yes nor a no
     * @property inAdminsGroup the same
     * @property next the token to use from now on, if it is another one. It has to be kept whatever the rest says, as the old one is used up
     */
    class Answered(val inUsersGroup: Boolean?, val inAdminsGroup: Boolean?, val next: Secret?) : Again

    /** It is away, or has trouble. The question can be asked again with the same token. */
    object Nothing : Again
}

/** Where the browser goes when it comes back from the provider. */
sealed interface Back {
    /** To the app's own address. */
    class ToApp(val url: URI) : Back

    /** Signed in to the backoffice, with this key. */
    class ToBackoffice(val key: String) : Back

    /** Back to the backoffice's sign-in page, which says why. */
    class NotToBackoffice(val problem: SignInProblem) : Back
}

/** Why somebody didn't get into the backoffice. The name in small letters is in the address of the page, and nothing else is. */
enum class SignInProblem { CANCELLED, FAILED, AGAIN, NOT_ADMINISTRATOR, NO_GROUPS, ENDED }

/**
 * Signing in with OpenID Connect. The browser goes app -> server -> provider -> server -> app, and the app gets a code that is good for one use, for two minutes,
 * and only together with the verifier it kept. All that is known about providers is in the settings.
 *
 * What protects each step: `state` (the answer belongs to an attempt we began), a cookie (it is the same browser), PKCE towards the provider,
 * `nonce` (the token was made for this attempt), an address of its own for each provider (an answer can't come from another one), and PKCE again towards the app.
 *
 * The backoffice uses the same client at the provider, and so the same address to come back to. What was begun for one can't be finished as the other: the attempt
 * says which it is, each has its own cookie, and an attempt for the backoffice never gets a code that the app's [finish] could take. It ends with the
 * backoffice's own cookie in the same browser instead.
 *
 * The groups are read each time somebody comes back, whatever they came for. What they say about the app and about the backoffice counts at once, for both.
 */
@Component
class Providers(
    private val settings: KortopiaProperties, private val db: Database, private val clock: Clock, private val membership: Membership, private val backoffice: BackofficeSessions,
) {
    class Start(val url: URI, val browser: String)

    private val jdbc = db.jdbc
    private val found = ConcurrentHashMap<String, Pair<OIDCProviderMetadata, Long>>()

    fun start(id: String, challenge: String, appState: String): Start = start(id, challenge, appState, forBackoffice = false)

    fun startBackoffice(id: String): Start {
        if (id !in settings.backofficeProviders) throw notFound("There is no such provider")
        return start(id, "", "", forBackoffice = true)
    }

    private fun start(id: String, challenge: String, appState: String, forBackoffice: Boolean): Start {
        val provider = provider(id)
        val metadata = metadata(id)
        val state = Keys.new()
        val browser = Keys.new()
        val nonce = Nonce()
        val verifier = CodeVerifier()
        jdbc.update(
            """INSERT INTO oidc_attempt (state_hash, provider, nonce, verifier, browser_hash, app_challenge, app_state, expires_at, backoffice)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            Keys.hash(state), id, nonce.value, verifier.value, Keys.hash(browser), challenge, appState, clock.millis() + AT_PROVIDER.toMillis(), forBackoffice,
        )
        val scope = Scope("openid", "email", "profile").apply {
            if (provider.asksForGroups) add(provider.groupsScopeOrDefault)
            if (!forBackoffice && mayRefresh(id)) add(OFFLINE)
        }
        val url = AuthenticationRequest.Builder(ResponseType.CODE, scope, ClientID(provider.clientId), callback(id))
            .endpointURI(metadata.authorizationEndpointURI).state(State(state)).nonce(nonce)
            .codeChallenge(verifier, CodeChallengeMethod.S256).build().toURI()
        return Start(url, browser)
    }

    private class Attempt(val nonce: String, val verifier: String, val browserHash: String, val appState: String, val forBackoffice: Boolean)

    /**
     * The provider has sent the user back.
     *
     * @param appBrowser from the cookie of a sign-in that was begun for the app
     * @param backofficeBrowser the same for the backoffice
     */
    fun callback(id: String, state: String?, code: String?, error: String?, issuer: String?, appBrowser: String?, backofficeBrowser: String?): Back {
        provider(id)
        val stateHash = Keys.hash(state ?: throw unknownAttempt())
        val attempt = jdbc.query(
            "SELECT * FROM oidc_attempt WHERE state_hash = ? AND provider = ? AND code_hash IS NULL AND expires_at > ?",
            { rs, _ -> Attempt(rs.getString("nonce"), rs.getString("verifier"), rs.getString("browser_hash"), rs.getString("app_state"), rs.getBoolean("backoffice")) },
            stateHash, id, clock.millis(),
        ).firstOrNull() ?: throw unknownAttempt()
        val browser = if (attempt.forBackoffice) backofficeBrowser else appBrowser
        if (browser == null || !Keys.same(Keys.hash(browser), attempt.browserHash)) throw unknownAttempt()
        return if (attempt.forBackoffice) toBackoffice(id, stateHash, attempt, code, error, issuer) else Back.ToApp(toApp(id, stateHash, attempt, code, error, issuer))
    }

    private fun toApp(id: String, stateHash: String, attempt: Attempt, code: String?, error: String?, issuer: String?): URI {
        if (code == null || error != null || (issuer != null && issuer != metadata(id).issuer.value)) {
            jdbc.update("DELETE FROM oidc_attempt WHERE state_hash = ?", stateHash)
            return app("error" to if (error == "access_denied") "cancelled" else "failed", "state" to attempt.appState)
        }
        val person = askSafely(id, code, attempt)?.let(::judge)?.person?.let { person ->
            if (person.refresh == null || (person.inUsersGroup == true && mayRefresh(id))) return@let person
            if (mayRefresh(id)) revoke(id, person.refresh)
            person.copy(refresh = null)
        }
        // The address passed through the person's own browser, where they can take the scope out of it. Nobody could then be asked whether they may go on.
        val without = person != null && person.inUsersGroup == true && person.refresh == null && mayRefresh(id) && membership.givesTokens(person.issuer)
        if (without) log.warn("{} gave no refresh token this time, so somebody couldn't sign in. Does the client still have the scope '{}'?", id, OFFLINE)
        if (person == null || without) {
            jdbc.update("DELETE FROM oidc_attempt WHERE state_hash = ?", stateHash)
            return app("error" to "failed", "state" to attempt.appState)
        }
        val ours = Keys.new()
        val refresh = person.refresh?.let { SealedTokens.seal(it.value.toByteArray(), SealedTokens.keyFrom(ours), stateHash) }
        val saved = jdbc.update(
            """UPDATE oidc_attempt SET code_hash = ?, issuer = ?, subject = ?, email = ?, email_verified = ?, preferred_name = ?, in_users_group = ?, refresh_token = ?,
               expires_at = ?
               WHERE state_hash = ? AND code_hash IS NULL AND backoffice = FALSE""",
            Keys.hash(ours), person.issuer, person.subject, person.email, person.emailVerified, person.name, person.inUsersGroup, refresh, clock.millis() + AT_APP.toMillis(), stateHash,
        )
        if (saved != 1) throw unknownAttempt()
        return app("code" to ours, "state" to attempt.appState)
    }

    private fun toBackoffice(id: String, stateHash: String, attempt: Attempt, code: String?, error: String?, issuer: String?): Back {
        // Used up before anything else, so that it can't be used twice at the same time.
        if (jdbc.update("DELETE FROM oidc_attempt WHERE state_hash = ? AND backoffice = TRUE", stateHash) != 1) throw unknownAttempt()
        if (code == null || error != null) return Back.NotToBackoffice(if (error == "access_denied") SignInProblem.CANCELLED else SignInProblem.FAILED)
        val group = settings.backofficeProviders[id]?.adminsGroup ?: return Back.NotToBackoffice(SignInProblem.FAILED)
        val told = askSafely(id, code, attempt, issuer)?.let(::judge) ?: return Back.NotToBackoffice(SignInProblem.FAILED)
        return when {
            told.groups == null -> Back.NotToBackoffice(SignInProblem.NO_GROUPS)
            group !in told.groups -> Back.NotToBackoffice(SignInProblem.NOT_ADMINISTRATOR)
            else -> Back.ToBackoffice(backoffice.begin(told.person, group))
        }
    }

    /** @property groups null when they weren't asked for, or when the provider said nothing about them */
    private class Told(val person: Person, val groups: Set<String>?)

    /** What the groups mean, for the one who signs in and for where they are signed in already. */
    private fun judge(told: Told): Told {
        val provider = provider(told.person.provider)
        if (provider.asksForGroups && told.groups == null) {
            log.warn(
                "{} said nothing about groups: there is no claim '{}'. Does it know the scope '{}', and did the person allow it?",
                told.person.provider, provider.groupsClaimOrDefault, provider.groupsScopeOrDefault,
            )
        }
        val mayUse = if (provider.usersGroup.isBlank()) null else told.groups?.contains(provider.usersGroup) ?: false
        when {
            mayUse != false -> membership.confirm(told.person)
            told.groups != null -> membership.refuse(told.person.issuer, told.person.subject) // not when nothing was said: that is no reason to end the others
        }
        if (told.groups != null && provider.adminsGroup !in told.groups) backoffice.endAll(told.person.issuer, told.person.subject)
        return Told(told.person.copy(inUsersGroup = mayUse), told.groups)
    }

    /** Is the provider asked again while the app is in use? Only where its group decides, and if it says that it knows how: not all do. */
    private fun mayRefresh(id: String): Boolean =
        provider(id).usersGroup.isNotBlank() && metadata(id).scopes?.contains(OFFLINE) == true

    /**
     * Asks the provider about somebody who is signed in, with the token it gave. The groups come with the answer.
     * The old token may be used up afterwards, so what comes back must be kept.
     */
    fun askAgain(id: String, issuer: String, subject: String, token: Secret): Again {
        val provider = settings.providers[id]?.takeIf { it.issuer == issuer && it.usersGroup.isNotBlank() } ?: return Again.Nothing
        val body = try {
            val answer = tokenRequest(id, RefreshTokenGrant(RefreshToken(token.value))).toHTTPRequest().limited().send()
            val body = answer.bodyAsJSONObject
            if (answer.statusCode != 200) {
                val error = body["error"] as? String
                if (answer.statusCode in 400..499 && error in CLEAR_NO) return Again.No(everywhere = error == "access_denied")
                log.warn("{} can't say now whether somebody may go on: {} {}", id, answer.statusCode, error?.printable()?.take(60))
                return Again.Nothing
            }
            body
        } catch (failure: Exception) {
            log.warn("{} can't be asked now whether somebody may go on: {}", id, failure.javaClass.simpleName) // no text from the answer: there can be a token in it
            return Again.Nothing
        }
        val next = (body["refresh_token"] as? String)?.takeIf { it.isNotBlank() && it != token.value }?.let(::Secret)
        val groups = try {
            val access = BearerAccessToken(body["access_token"] as String)
            // The same checks as when they signed in. It has no nonce, as nobody was sent to the provider.
            val told = (body["id_token"] as? String)?.let { read(id, JWTParser.parse(it), null, access) } ?: readUserInfo(id, access)
            check(told != null && told.person.subject == subject) { "the answer is about somebody else" }
            if (told.groups == null) log.warn("{} said nothing about groups when it was asked again", id)
            told.groups
        } catch (failure: Exception) {
            log.warn("The answer from {} about somebody who is signed in isn't right: {}", id, failure.javaClass.simpleName)
            null
        }
        return Again.Answered(groups?.contains(provider.usersGroup), if (provider.adminsGroup.isBlank()) null else groups?.contains(provider.adminsGroup), next)
    }

    /** Tells the provider that a token won't be used any more, if it wants to know. It matters little if it doesn't work: nobody has the token. */
    fun revoke(id: String, token: Secret) {
        try {
            val provider = settings.providers[id] ?: return
            val address = metadata(id).revocationEndpointURI ?: return
            val refresh = RefreshToken(token.value)
            val request = authentication(id)?.let { TokenRevocationRequest(address, it, refresh) } ?: TokenRevocationRequest(address, ClientID(provider.clientId), refresh)
            val answer = request.toHTTPRequest().limited().send()
            if (answer.statusCode != 200) log.warn("{} didn't take a token back: {}", id, answer.statusCode)
        } catch (failure: Exception) {
            log.warn("{} couldn't be told that a token is over: {}", id, failure.javaClass.simpleName)
        }
    }

    /** Null if the provider's answer isn't right. The reason is for whoever runs the server: it names no person, and never the code or the token. */
    private fun askSafely(id: String, code: String, attempt: Attempt, issuer: String? = null): Told? = try {
        check(issuer == null || issuer == metadata(id).issuer.value) { "the answer is from another issuer" }
        ask(id, code, attempt.nonce, attempt.verifier)
    } catch (failure: Exception) {
        log.warn("Signing in with {} failed: {}", id, failure.javaClass.simpleName + ": " + failure.message?.take(200))
        null
    }

    /** The code is used up by the first try, right or wrong. */
    fun finish(code: String, verifier: String): Person {
        val now = clock.millis()
        val (challenge, person) = jdbc.query(
            """DELETE FROM oidc_attempt WHERE code_hash = ? AND expires_at > ? AND backoffice = FALSE
               RETURNING app_challenge, provider, issuer, subject, email, email_verified, preferred_name, in_users_group, refresh_token, state_hash""",
            { rs, _ ->
                val inGroup = rs.getBoolean(8).takeIf { !rs.wasNull() }
                val refresh = rs.getString(9)?.let { SealedTokens.open(it, SealedTokens.keyFrom(code), rs.getString(10)) }?.let { Secret(String(it)) }
                rs.getString(1) to Person(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getString(7), inGroup, refresh)
            },
            Keys.hash(code), now,
        ).firstOrNull() ?: throw badCode()
        if (!Keys.same(Keys.hash(verifier), challenge)) throw badCode() // hash() is what PKCE's S256 is
        return person
    }

    /**
     * The user of a person: the one they are known as already, else the one an administrator made for their email.
     * An email is only believed when the provider has verified it **and** an administrator wrote it on the user. If users could write it themselves,
     * somebody could put your email on theirs and wait for you to sign in to it. An administrator is never found by email.
     *
     * Where a group decides who may use the app, those in it get a user the first time, and nobody else gets in. But not when there is a user here that may be theirs,
     * with the same email or name: they would be given an empty portfolio next to their own, or be let in again after being turned off.
     */
    fun userOf(person: Person, users: Users): User {
        if (person.inUsersGroup == false) throw notInGroup()
        return try {
            findOrMake(person, users)
        } catch (error: Exception) {
            // Two devices can come for the first time together. The one that was too late finds what the other made.
            if (error is DuplicateKeyException || (error is ApiException && error.code == "taken")) findOrMake(person, users) else throw error
        }
    }

    private fun findOrMake(person: Person, users: Users): User = db.write {
        fun already(): User? = jdbc.query(
            "SELECT u.* FROM app_user u JOIN identity i ON i.user_id = u.id WHERE i.issuer = ? AND i.subject = ?", Users.row, person.issuer, person.subject,
        ).firstOrNull()?.also { if (it.disabled) throw noUser() }
        already()?.let { return@write it }
        val email = person.email?.takeIf { person.emailVerified }
        val known = email?.let(users::byLogin)
        if (known != null && known.emailTrusted && !known.administrator && !known.disabled && !hasAnother(known.id, person.issuer)) {
            add(known.id, person)
            return@write known
        }
        if (!settings.signUp && person.inUsersGroup != true) return@write already() ?: throw noUser()
        // On PostgreSQL, another device of the same person can have been saved since we looked. Then this is the user it made, and not somebody else's.
        if (person.inUsersGroup == true && looksLikeSomebody(person, users)) return@write already() ?: throw notTied()
        // Without an email that already belongs to somebody: this is then another user.
        val new = users.create(freeName(person, users), email.takeIf { known == null }, null, administrator = false, emailTrusted = false)
        add(new.id, person)
        new
    }

    /**
     * A user with the same email, verified or not, as this only keeps somebody out. Or with the same name, if this provider doesn't know that user yet:
     * with another person of the provider on it, the name is only the same by chance.
     */
    private fun looksLikeSomebody(person: Person, users: Users): Boolean =
        person.email?.let(users::byLogin) != null || name(person)?.let(users::byLogin)?.let { !hasAnother(it.id, person.issuer) } ?: false

    /** Asked for by the user, who is signed in. */
    fun link(user: String, person: Person) = db.write {
        if (person.inUsersGroup == false) throw notInGroup()
        val owner = jdbc.query("SELECT user_id FROM identity WHERE issuer = ? AND subject = ?", { rs, _ -> rs.getString(1) }, person.issuer, person.subject).firstOrNull()
        if (owner == null) add(user, person)
        else if (owner != user) throw ApiException(HttpStatus.CONFLICT, "taken", "Another user signs in with that")
    }

    fun unlink(user: String, identity: String) = db.write {
        jdbc.update("UPDATE app_user SET portfolio_rev = portfolio_rev WHERE id = ?", user) // one at a time for each user
        val others = jdbc.query("SELECT id, issuer FROM identity WHERE user_id = ?", { rs, _ -> rs.getString(1) to rs.getString(2) }, user).toMap()
        val issuer = others[identity] ?: throw notFound("There is no such provider on this user")
        if (membership.decides(issuer)) throw ApiException(HttpStatus.CONFLICT, "provider_decides", "This provider decides whether you may use the server")
        val password = jdbc.query("SELECT password_hash FROM app_user WHERE id = ?", { rs, _ -> rs.getString(1) ?: "" }, user).first()
        if (others.size == 1 && password.isEmpty()) throw ApiException(HttpStatus.CONFLICT, "last_way_in", "Set a password first")
        remember(user)
        jdbc.update("DELETE FROM identity WHERE id = ? AND user_id = ?", identity, user)
    }

    /**
     * By an administrator, when somebody's account at the provider was made again: it is then another person to us, and the old one is in the way.
     * All sessions end, as nothing says any more that the user is in the group. With their email on the user, the next sign-in finds it.
     */
    fun forget(user: String) = db.write {
        jdbc.update("UPDATE app_user SET portfolio_rev = portfolio_rev WHERE id = ?", user) // one at a time for each user
        val found = jdbc.query("SELECT administrator, password_hash FROM app_user WHERE id = ?", { rs, _ -> rs.getBoolean(1) to rs.getString(2) }, user).firstOrNull()
            ?: throw notFound("There is no such user")
        // An administrator is never found by email, so this could leave the server without anybody to look after it.
        if (found.first && found.second == null) throw ApiException(HttpStatus.CONFLICT, "last_way_in", "Set a password first")
        remember(user)
        jdbc.update("DELETE FROM identity WHERE user_id = ?", user)
        jdbc.update("DELETE FROM session WHERE user_id = ?", user)
        Unit
    }

    /** Before a person is no longer tied to the user. They are the same person all the same, see [BackofficeSessions]. */
    private fun remember(user: String) {
        backoffice.endOf(user)
        jdbc.update("INSERT INTO identity_past (user_id, issuer, subject) SELECT user_id, issuer, subject FROM identity WHERE user_id = ? ON CONFLICT DO NOTHING", user)
    }

    fun forgetExpired() {
        jdbc.update("DELETE FROM oidc_attempt WHERE expires_at <= ?", clock.millis())
    }

    /** Is there a person at this provider tied to the user? */
    fun hasAnother(user: String, issuer: String): Boolean =
        jdbc.query("SELECT 1 FROM identity WHERE user_id = ? AND issuer = ?", { _, _ -> 1 }, user, issuer).isNotEmpty()

    private fun add(user: String, person: Person) {
        jdbc.update(
            "INSERT INTO identity (id, user_id, issuer, subject, provider, email, created_at, confirmed_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            UUID.randomUUID().toString(), user, person.issuer, person.subject, person.provider, person.email, clock.millis(), clock.millis(),
        )
    }

    private fun name(person: Person): String? = nameFor(person.name ?: person.email?.substringBefore('@') ?: "")

    /** The username that somebody with this name at the provider would get. */
    fun nameFor(name: String): String? = name.filter { it.isLetterOrDigit() || it in "._-" }.take(30).takeIf { it.matches(Users.USERNAME) }

    private fun freeName(person: Person, users: Users): String {
        val base = name(person) ?: "user"
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base$it" }.take(1000).first { users.byLogin(it) == null }
    }

    /** Swaps the provider's code for a token, and checks it: signature, issuer, that it is for us, its time and the nonce. */
    private fun ask(id: String, code: String, nonce: String, verifier: String): Told {
        val grant = AuthorizationCodeGrant(AuthorizationCode(code), callback(id), CodeVerifier(verifier))
        val answer = OIDCTokenResponseParser.parse(tokenRequest(id, grant).toHTTPRequest().limited().send())
        if (!answer.indicatesSuccess()) throw IllegalStateException("the provider refused the code: ${answer.toErrorResponse().errorObject?.code}")
        val tokens = answer.toSuccessResponse().tokens.toOIDCTokens()
        val told = read(id, tokens.idToken ?: throw IllegalStateException("no ID token"), Nonce(nonce), tokens.accessToken)
        return Told(told.person.copy(refresh = tokens.refreshToken?.value?.takeIf { it.length <= LONGEST_TOKEN }?.let(::Secret)), told.groups)
    }

    private fun tokenRequest(id: String, grant: AuthorizationGrant): TokenRequest {
        val address = metadata(id).tokenEndpointURI
        return (authentication(id)?.let { TokenRequest.Builder(address, it, grant) } ?: TokenRequest.Builder(address, ClientID(provider(id).clientId), grant)).build()
    }

    /** Null for a client without a secret. */
    private fun authentication(id: String): ClientAuthentication? {
        val provider = provider(id)
        if (provider.clientSecret.isBlank()) return null
        val methods = metadata(id).tokenEndpointAuthMethods
        val post = methods != null && ClientAuthenticationMethod.CLIENT_SECRET_BASIC !in methods
        return if (post) ClientSecretPost(ClientID(provider.clientId), ClientSecret(provider.clientSecret)) else ClientSecretBasic(ClientID(provider.clientId), ClientSecret(provider.clientSecret))
    }

    /** What the ID token says, after checking it. [nonce]: of the sign-in it was made for. */
    private fun read(id: String, token: JWT, nonce: Nonce?, access: AccessToken): Told {
        val provider = provider(id)
        val metadata = metadata(id)
        val algorithm = JWSAlgorithm.parse(token.header.algorithm.name)
        // Only signatures made with a private key. "none" and those made with a shared secret are out.
        if (algorithm !in JWSAlgorithm.Family.SIGNATURE) throw IllegalStateException("the ID token is signed with $algorithm")
        val claims = IDTokenValidator(metadata.issuer, ClientID(provider.clientId), algorithm, metadata.jwkSetURI.toURL()).validate(token, nonce)
        var email = claims.getStringClaim("email")
        var verified = claims.getClaim("email_verified") == true
        var name = claims.getStringClaim("preferred_username")
        var groups = if (provider.asksForGroups) groups(claims.getClaim(provider.groupsClaimOrDefault)) else null
        if ((email == null && nonce != null) || (provider.asksForGroups && groups == null)) {
            // Some providers only tell it here. The email only matters when somebody signs in.
            val more = readUserInfo(id, access)
            if (more != null && more.person.subject == claims.subject.value) {
                if (email == null) {
                    email = more.person.email
                    verified = more.person.emailVerified
                }
                name = name ?: more.person.name
                groups = groups ?: more.groups
            }
        }
        return Told(Person(id, metadata.issuer.value, claims.subject.value, email?.printable()?.take(254), email != null && verified, name?.printable()), groups)
    }

    private fun readUserInfo(id: String, access: AccessToken): Told? {
        val metadata = metadata(id)
        val provider = provider(id)
        val answer = UserInfoResponse.parse(UserInfoRequest(metadata.userInfoEndpointURI ?: return null, access).toHTTPRequest().limited().send())
        val info = if (answer.indicatesSuccess()) answer.toSuccessResponse().userInfo ?: return null else return null
        val person = Person(id, metadata.issuer.value, info.subject.value, info.emailAddress, info.getClaim("email_verified") == true, info.preferredUsername)
        return Told(person, if (provider.asksForGroups) groups(info.getClaim(provider.groupsClaimOrDefault)) else null)
    }

    /** PostgreSQL can't save all of the others. */
    private fun String.printable() = filterNot { it.isISOControl() }

    /** A list of names, or one name. A name is never taken apart, as it can have spaces and commas. Null if it is something else, or nothing. */
    private fun groups(claim: Any?): Set<String>? = when (claim) {
        is Collection<*> -> claim.filterIsInstance<String>().takeIf { it.size == claim.size }?.toSet()
        is String -> setOf(claim)
        else -> null
    }

    private fun provider(id: String) = settings.providers[id] ?: throw notFound("There is no such provider")

    private fun metadata(id: String): OIDCProviderMetadata {
        val now = clock.millis()
        found[id]?.let { (metadata, until) -> if (until > now) return metadata }
        val metadata = try {
            // Refuses an answer that says it is another issuer.
            OIDCProviderMetadata.resolve(Issuer(provider(id).issuer), TIMEOUT, TIMEOUT)
        } catch (error: Exception) {
            log.warn("The provider {} can't be reached: {}", id, error.message?.take(200))
            throw ApiException(HttpStatus.BAD_GATEWAY, "provider_unavailable", "The provider can't be reached right now")
        }
        found[id] = metadata to now + Duration.ofHours(1).toMillis()
        return metadata
    }

    private fun callback(id: String) = URI("${settings.publicUrl.trimEnd('/')}/api/v1/auth/oidc/$id/callback")

    /** Always the address in the settings, never one from the request. */
    private fun app(vararg values: Pair<String, String>): URI {
        val query = values.joinToString("&") { (key, value) -> "$key=" + URLEncoder.encode(value, Charsets.UTF_8) }
        return URI(settings.appRedirect + (if ('?' in settings.appRedirect) "&" else "?") + query)
    }

    private fun HTTPRequest.limited() = apply { connectTimeout = TIMEOUT; readTimeout = TIMEOUT; followRedirects = false }

    private fun unknownAttempt() = invalid("This sign-in wasn't begun here, or it took too long. Begin again in the app")
    private fun badCode() = ApiException(HttpStatus.BAD_REQUEST, "bad_code", "The code is wrong, used or too old. Begin again")
    private fun noUser() = ApiException(HttpStatus.FORBIDDEN, "no_user", "There is no user for you on this server. Ask its administrator")
    private fun notTied() = ApiException(
        HttpStatus.FORBIDDEN, "no_user", "There is a user here that may be yours, but this provider isn't added to it. Sign in with its password and add it, or ask the administrator",
    )
    private fun notInGroup() = ApiException(HttpStatus.FORBIDDEN, "not_in_group", "You don't have access to this server. Ask the one who runs it")

    private companion object {
        val log = LoggerFactory.getLogger(Providers::class.java)!!
        val AT_PROVIDER: Duration = Duration.ofMinutes(10)
        val AT_APP: Duration = Duration.ofMinutes(2)
        const val TIMEOUT = 5000
        const val LONGEST_TOKEN = 8000

        /** Lets a token live longer than the browser's visit to the provider. The app's sign-in window forgets everything when it closes. */
        const val OFFLINE = "offline_access"

        /** The token is over, or the person was turned off (`invalid_grant`), or may not use this any more (`access_denied`). All else is trouble. */
        val CLEAR_NO = setOf("invalid_grant", "access_denied")
    }
}
