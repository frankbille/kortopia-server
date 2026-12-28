package dk.frankbille.kortopia.server.users

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.oauth2.sdk.AuthorizationCode
import com.nimbusds.oauth2.sdk.AuthorizationCodeGrant
import com.nimbusds.oauth2.sdk.ResponseType
import com.nimbusds.oauth2.sdk.Scope
import com.nimbusds.oauth2.sdk.TokenRequest
import com.nimbusds.oauth2.sdk.auth.ClientAuthenticationMethod
import com.nimbusds.oauth2.sdk.auth.ClientSecretBasic
import com.nimbusds.oauth2.sdk.auth.ClientSecretPost
import com.nimbusds.oauth2.sdk.auth.Secret
import com.nimbusds.oauth2.sdk.http.HTTPRequest
import com.nimbusds.oauth2.sdk.id.ClientID
import com.nimbusds.oauth2.sdk.id.Issuer
import com.nimbusds.oauth2.sdk.id.State
import com.nimbusds.oauth2.sdk.pkce.CodeChallengeMethod
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier
import com.nimbusds.openid.connect.sdk.AuthenticationRequest
import com.nimbusds.openid.connect.sdk.Nonce
import com.nimbusds.openid.connect.sdk.OIDCTokenResponseParser
import com.nimbusds.openid.connect.sdk.UserInfoRequest
import com.nimbusds.openid.connect.sdk.UserInfoResponse
import com.nimbusds.openid.connect.sdk.op.OIDCProviderMetadata
import com.nimbusds.openid.connect.sdk.validators.IDTokenValidator
import dk.frankbille.kortopia.server.Settings
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.invalid
import dk.frankbille.kortopia.server.web.notFound
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.net.URI
import java.net.URLEncoder
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Who somebody is, according to a provider that has been asked. */
data class Person(val provider: String, val issuer: String, val subject: String, val email: String?, val emailVerified: Boolean, val name: String?)

/**
 * Signing in with OpenID Connect. The browser goes app -> server -> provider -> server -> app, and the app gets a code that is good for one use, for two minutes,
 * and only together with the verifier it kept. All that is known about providers is in the settings.
 *
 * What protects each step: `state` (the answer belongs to an attempt we began), a cookie (it is the same browser), PKCE towards the provider,
 * `nonce` (the token was made for this attempt), an address of its own for each provider (an answer can't come from another one), and PKCE again towards the app.
 */
@Component
class Providers(private val settings: Settings, private val db: Database, private val clock: Clock) {
    class Start(val url: URI, val browser: String)

    private val jdbc = db.jdbc
    private val found = ConcurrentHashMap<String, Pair<OIDCProviderMetadata, Long>>()

    fun start(id: String, challenge: String, appState: String): Start {
        val provider = provider(id)
        val metadata = metadata(id)
        val state = Keys.new()
        val browser = Keys.new()
        val nonce = Nonce()
        val verifier = CodeVerifier()
        jdbc.update(
            """INSERT INTO oidc_attempt (state_hash, provider, nonce, verifier, browser_hash, app_challenge, app_state, expires_at)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
            Keys.hash(state), id, nonce.value, verifier.value, Keys.hash(browser), challenge, appState, clock.millis() + AT_PROVIDER.toMillis(),
        )
        val url = AuthenticationRequest.Builder(ResponseType.CODE, Scope("openid", "email", "profile"), ClientID(provider.clientId), callback(id))
            .endpointURI(metadata.authorizationEndpointURI).state(State(state)).nonce(nonce)
            .codeChallenge(verifier, CodeChallengeMethod.S256).build().toURI()
        return Start(url, browser)
    }

    private class Attempt(val nonce: String, val verifier: String, val browserHash: String, val appState: String)

    /** The provider has sent the user back. Returns the app's address with a code, or with an error. */
    fun callback(id: String, state: String?, code: String?, error: String?, issuer: String?, browser: String?): URI {
        provider(id)
        val stateHash = Keys.hash(state ?: throw unknownAttempt())
        val attempt = jdbc.query(
            "SELECT * FROM oidc_attempt WHERE state_hash = ? AND provider = ? AND code_hash IS NULL AND expires_at > ?",
            { rs, _ -> Attempt(rs.getString("nonce"), rs.getString("verifier"), rs.getString("browser_hash"), rs.getString("app_state")) },
            stateHash, id, clock.millis(),
        ).firstOrNull() ?: throw unknownAttempt()
        if (browser == null || !Keys.same(Keys.hash(browser), attempt.browserHash)) throw unknownAttempt()
        if (code == null || error != null || (issuer != null && issuer != metadata(id).issuer.value)) {
            jdbc.update("DELETE FROM oidc_attempt WHERE state_hash = ?", stateHash)
            return app("error" to if (error == "access_denied") "cancelled" else "failed", "state" to attempt.appState)
        }
        val person = try {
            ask(id, code, attempt.nonce, attempt.verifier)
        } catch (failure: Exception) {
            // The reason is for whoever runs the server. It names no person, and never the code or the token.
            log.warn("Signing in with {} failed: {}", id, failure.javaClass.simpleName + ": " + failure.message?.take(200))
            jdbc.update("DELETE FROM oidc_attempt WHERE state_hash = ?", stateHash)
            return app("error" to "failed", "state" to attempt.appState)
        }
        val ours = Keys.new()
        val saved = jdbc.update(
            """UPDATE oidc_attempt SET code_hash = ?, issuer = ?, subject = ?, email = ?, email_verified = ?, preferred_name = ?, expires_at = ?
               WHERE state_hash = ? AND code_hash IS NULL""",
            Keys.hash(ours), person.issuer, person.subject, person.email, person.emailVerified, person.name, clock.millis() + AT_APP.toMillis(), stateHash,
        )
        if (saved != 1) throw unknownAttempt()
        return app("code" to ours, "state" to attempt.appState)
    }

    /** The code is used up by the first try, right or wrong. */
    fun finish(code: String, verifier: String): Person {
        val now = clock.millis()
        val (challenge, person) = jdbc.query(
            """DELETE FROM oidc_attempt WHERE code_hash = ? AND expires_at > ?
               RETURNING app_challenge, provider, issuer, subject, email, email_verified, preferred_name""",
            { rs, _ -> rs.getString(1) to Person(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getString(7)) },
            Keys.hash(code), now,
        ).firstOrNull() ?: throw badCode()
        if (!Keys.same(Keys.hash(verifier), challenge)) throw badCode() // hash() is what PKCE's S256 is
        return person
    }

    /**
     * The user of a person: the one they are known as already, else the one an administrator made for their email.
     * An email is only believed when the provider has verified it **and** an administrator wrote it on the user. If users could write it themselves,
     * somebody could put your email on theirs and wait for you to sign in to it. An administrator is never found by email.
     */
    fun userOf(person: Person, users: Users): User = db.write {
        jdbc.query(
            "SELECT u.* FROM app_user u JOIN identity i ON i.user_id = u.id WHERE i.issuer = ? AND i.subject = ?", Users.row, person.issuer, person.subject,
        ).firstOrNull()?.let { return@write if (it.disabled) throw noUser() else it }
        val email = person.email?.takeIf { person.emailVerified }
        val known = email?.let(users::byLogin)
        if (known != null && known.emailTrusted && !known.administrator && !known.disabled && !hasAnother(known.id, person.issuer)) {
            add(known.id, person)
            return@write known
        }
        if (!settings.signUp) throw noUser()
        // Without an email that already belongs to somebody: this is then another user.
        val new = users.create(freeName(person, users), email.takeIf { known == null }, null, administrator = false, emailTrusted = false)
        add(new.id, person)
        new
    }

    /** Asked for by the user, who is signed in. */
    fun link(user: String, person: Person) = db.write {
        val owner = jdbc.query("SELECT user_id FROM identity WHERE issuer = ? AND subject = ?", { rs, _ -> rs.getString(1) }, person.issuer, person.subject).firstOrNull()
        if (owner == null) add(user, person)
        else if (owner != user) throw ApiException(HttpStatus.CONFLICT, "taken", "Another user signs in with that")
    }

    fun unlink(user: String, identity: String) = db.write {
        jdbc.update("UPDATE app_user SET portfolio_rev = portfolio_rev WHERE id = ?", user) // one at a time for each user
        val others = jdbc.query("SELECT id FROM identity WHERE user_id = ?", { rs, _ -> rs.getString(1) }, user)
        if (identity !in others) throw notFound("There is no such provider on this user")
        val password = jdbc.query("SELECT password_hash FROM app_user WHERE id = ?", { rs, _ -> rs.getString(1) ?: "" }, user).first()
        if (others.size == 1 && password.isEmpty()) throw ApiException(HttpStatus.CONFLICT, "last_way_in", "Set a password first")
        jdbc.update("DELETE FROM identity WHERE id = ? AND user_id = ?", identity, user)
    }

    fun forgetExpired() {
        jdbc.update("DELETE FROM oidc_attempt WHERE expires_at <= ?", clock.millis())
    }

    private fun hasAnother(user: String, issuer: String): Boolean =
        jdbc.query("SELECT 1 FROM identity WHERE user_id = ? AND issuer = ?", { _, _ -> 1 }, user, issuer).isNotEmpty()

    private fun add(user: String, person: Person) {
        jdbc.update(
            "INSERT INTO identity (id, user_id, issuer, subject, provider, email, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
            UUID.randomUUID().toString(), user, person.issuer, person.subject, person.provider, person.email, clock.millis(),
        )
    }

    private fun freeName(person: Person, users: Users): String {
        val wanted = (person.name ?: person.email?.substringBefore('@') ?: "").filter { it.isLetterOrDigit() || it in "._-" }.take(30)
        val base = wanted.takeIf { it.matches(Users.USERNAME) } ?: "user"
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base$it" }.take(1000).first { users.byLogin(it) == null }
    }

    /** Swaps the provider's code for a token, and checks it: signature, issuer, that it is for us, its time and the nonce. */
    private fun ask(id: String, code: String, nonce: String, verifier: String): Person {
        val provider = provider(id)
        val metadata = metadata(id)
        val client = ClientID(provider.clientId)
        val grant = AuthorizationCodeGrant(AuthorizationCode(code), callback(id), CodeVerifier(verifier))
        val builder = if (provider.clientSecret.isBlank()) TokenRequest.Builder(metadata.tokenEndpointURI, client, grant) else {
            val secret = Secret(provider.clientSecret)
            val methods = metadata.tokenEndpointAuthMethods
            val post = methods != null && ClientAuthenticationMethod.CLIENT_SECRET_BASIC !in methods
            TokenRequest.Builder(metadata.tokenEndpointURI, if (post) ClientSecretPost(client, secret) else ClientSecretBasic(client, secret), grant)
        }
        val answer = OIDCTokenResponseParser.parse(builder.build().toHTTPRequest().limited().send())
        if (!answer.indicatesSuccess()) throw IllegalStateException("the provider refused the code: ${answer.toErrorResponse().errorObject?.code}")
        val tokens = answer.toSuccessResponse().tokens.toOIDCTokens()
        val token = tokens.idToken ?: throw IllegalStateException("no ID token")
        val algorithm = JWSAlgorithm.parse(token.header.algorithm.name)
        // Only signatures made with a private key. "none" and those made with a shared secret are out.
        if (algorithm !in JWSAlgorithm.Family.SIGNATURE) throw IllegalStateException("the ID token is signed with $algorithm")
        val claims = IDTokenValidator(metadata.issuer, client, algorithm, metadata.jwkSetURI.toURL()).validate(token, Nonce(nonce))
        var email = claims.getStringClaim("email")
        var verified = claims.getClaim("email_verified") == true
        var name = claims.getStringClaim("preferred_username")
        if (email == null && metadata.userInfoEndpointURI != null) {
            // Some providers only tell it here.
            val more = UserInfoResponse.parse(UserInfoRequest(metadata.userInfoEndpointURI, tokens.accessToken).toHTTPRequest().limited().send())
            val info = if (more.indicatesSuccess()) more.toSuccessResponse().userInfo else null
            if (info != null && info.subject == claims.subject) {
                email = info.emailAddress
                verified = info.getClaim("email_verified") == true
                name = name ?: info.preferredUsername
            }
        }
        return Person(id, metadata.issuer.value, claims.subject.value, email?.take(254), email != null && verified, name)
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

    private companion object {
        val log = LoggerFactory.getLogger(Providers::class.java)!!
        val AT_PROVIDER: Duration = Duration.ofMinutes(10)
        val AT_APP: Duration = Duration.ofMinutes(2)
        const val TIMEOUT = 5000
    }
}
