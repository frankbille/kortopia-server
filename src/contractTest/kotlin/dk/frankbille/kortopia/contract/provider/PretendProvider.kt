package dk.frankbille.kortopia.contract.provider

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.kept.Checksum
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.time.Duration
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * A small OpenID Connect provider on this machine. It checks what the server sends as a real one does, and answers
 * about the people it is told of.
 *
 * @param givesRefreshTokens does it know the scope `offline_access`? Its refresh tokens are good for one use
 * @param tellsOnlyWhoItIs the ID token has nothing but the subject. The rest is told at `/userinfo`
 */
class PretendProvider(
    private val givesRefreshTokens: Boolean = false,
    private val secretIsSent: SecretIsSent = SecretIsSent.IN_HEADER,
    private val tellsOnlyWhoItIs: Boolean = false,
) : AutoCloseable {

    private class Approval(
        val person: PretendPerson,
        val request: Map<String, String>,
    )

    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val approvals = ConcurrentHashMap<String, Approval>()
    private val people = ConcurrentHashMap<String, PretendPerson>()
    private val refreshTokens = ConcurrentHashMap<String, String>()
    private val accessTokens = ConcurrentHashMap<String, PretendPerson>()
    private val failures = ConcurrentHashMap<String, ProviderFailure>()

    val signature = ProviderSignature()

    /** Writes the ID token with these claims. Only another one in tests of what the server doesn't believe. */
    var writeIdToken: (Map<String, Any>) -> String = signature::sign

    /** So long it takes to answer at `/token`. */
    var takes: Duration = Duration.ZERO

    /** How many wait for an answer at `/token`. */
    val askedNow = AtomicInteger()

    val issuer = "http://127.0.0.1:${http.address.port}"

    /** The subjects of those the server has asked about again, with a refresh token that was good. */
    val askedAgain = CopyOnWriteArrayList<String>()

    /** The subjects of those it was asked about again, but had trouble with. */
    val failedAbout = CopyOnWriteArrayList<String>()

    /** Refresh tokens that weren't known, or had been used already. Always empty when the server does it right. */
    val badRefreshTokens = CopyOnWriteArrayList<String>()

    /** Refresh tokens the server said it is done with. */
    val revoked = CopyOnWriteArrayList<String>()

    /** The subjects whose refresh tokens those were. */
    val revokedFor = CopyOnWriteArrayList<String>()

    init {
        http.createContext("/.well-known/openid-configuration") { it.answer(200, configuration()) }
        http.createContext("/keys") { it.answer(200, mapOf("keys" to listOf(signature.publicKey()))) }
        http.createContext("/token", ::token)
        http.createContext("/userinfo", ::userInfo)
        http.createContext("/revoke", ::revoke)
        http.executor = Executors.newVirtualThreadPerTaskExecutor()
        http.start()
    }

    /** The settings that make the server use this provider, as the one with the name `main`. */
    fun settings(): Map<String, String> =
        buildMap {
            put("KORTOPIA_PUBLIC_URL", PUBLIC_URL)
            put("KORTOPIA_OIDC_MAIN_NAME", "Moss ID")
            put("KORTOPIA_OIDC_MAIN_ISSUER", issuer)
            put("KORTOPIA_OIDC_MAIN_CLIENTID", CLIENT)
            if (secretIsSent != SecretIsSent.NEVER) {
                put("KORTOPIA_OIDC_MAIN_CLIENTSECRET", SECRET)
            }
        }

    /**
     * The person signs in on the provider's page.
     *
     * @param address where the server sent the browser
     * @return where the provider sends the browser afterwards: the path and the query
     */
    fun approve(
        address: String,
        person: PretendPerson,
    ): String {
        check(address.startsWith("$issuer/authorize?")) { "The server sent the browser to $address" }
        val request = query(URI(address).rawQuery)
        check(request["client_id"] == CLIENT) { "The server asked for $request" }
        check(request["response_type"] == "code") { "The server asked for $request" }
        check(request["code_challenge_method"] == "S256") { "The server asked for $request" }
        val code = "code-${UUID.randomUUID()}"
        approvals[code] = Approval(person, request)
        people[person.subject] = person
        val back = request.getValue("redirect_uri")
        check(back == "$PUBLIC_URL/api/v1/auth/oidc/main/callback") { "The server wants the browser back at $back" }
        return "${back.removePrefix(PUBLIC_URL)}?code=$code&state=${request["state"]}"
    }

    /** From now on the provider says this about the person with the same subject. */
    fun change(person: PretendPerson) {
        people[person.subject] = person
    }

    /** The account is gone, so nothing is said about the person any more. */
    fun remove(person: PretendPerson) {
        people.remove(person.subject)
    }

    /** From now on it can't be asked about the person again. The token it was asked with stays good. */
    fun failAbout(
        person: PretendPerson,
        failure: ProviderFailure,
    ) {
        failures[person.subject] = failure
    }

    override fun close() {
        http.stop(0)
    }

    private fun configuration(): Map<String, Any> =
        buildMap {
            put("issuer", issuer)
            put("authorization_endpoint", "$issuer/authorize")
            put("token_endpoint", "$issuer/token")
            put("jwks_uri", "$issuer/keys")
            put("response_types_supported", listOf("code"))
            put("subject_types_supported", listOf("public"))
            put("id_token_signing_alg_values_supported", listOf("RS256"))
            put("token_endpoint_auth_methods_supported", listOf(secretIsSent.method))
            if (tellsOnlyWhoItIs) {
                put("userinfo_endpoint", "$issuer/userinfo")
            }
            if (givesRefreshTokens) {
                put("scopes_supported", listOf("openid", "offline_access"))
                put("revocation_endpoint", "$issuer/revoke")
            }
        }

    private fun token(exchange: HttpExchange) {
        val form = form(exchange)
        if (!isTheClient(exchange, form)) {
            return exchange.answer(401, mapOf("error" to "invalid_client"))
        }
        askedNow.incrementAndGet()
        Thread.sleep(takes)
        askedNow.decrementAndGet()
        when (form["grant_type"]) {
            "authorization_code" -> tokenForCode(exchange, form)
            "refresh_token" -> tokenForRefreshToken(exchange, form)
            else -> exchange.answer(400, mapOf("error" to "unsupported_grant_type"))
        }
    }

    private fun tokenForCode(
        exchange: HttpExchange,
        form: Map<String, String>,
    ) {
        val approval = approvals.remove(form["code"].orEmpty())
        val isRight = approval != null &&
            Checksum.of(form["code_verifier"].orEmpty()) == approval.request["code_challenge"] &&
            form["redirect_uri"] == approval.request["redirect_uri"]
        if (!isRight) {
            return exchange.answer(400, mapOf("error" to "invalid_grant"))
        }
        val scopes = approval.request.getValue("scope").split(' ')
        exchange.answer(200, tokens(approval.person, approval.request["nonce"], "offline_access" in scopes))
    }

    private fun tokenForRefreshToken(
        exchange: HttpExchange,
        form: Map<String, String>,
    ) {
        val token = form["refresh_token"].orEmpty()
        val failure = refreshTokens[token]?.let(failures::get)
        if (failure != null) {
            failedAbout += refreshTokens.getValue(token)
            return exchange.answer(failure.status, mapOf("error" to failure.error))
        }
        val subject = refreshTokens.remove(token)
        if (subject == null) {
            badRefreshTokens += token
            return exchange.answer(400, mapOf("error" to "invalid_grant"))
        }
        askedAgain += subject
        val person = people[subject] ?: return exchange.answer(400, mapOf("error" to "invalid_grant"))
        exchange.answer(200, tokens(person, null, true))
    }

    private fun userInfo(exchange: HttpExchange) {
        val token = exchange.requestHeaders.getFirst("Authorization").orEmpty().removePrefix("Bearer ")
        val person = accessTokens[token] ?: return exchange.answer(401, mapOf("error" to "invalid_token"))
        exchange.answer(200, person.claims())
    }

    private fun revoke(exchange: HttpExchange) {
        val form = form(exchange)
        if (!isTheClient(exchange, form)) {
            return exchange.answer(401, mapOf("error" to "invalid_client"))
        }
        val token = form["token"].orEmpty()
        refreshTokens.remove(token)?.let { revokedFor += it }
        revoked += token
        exchange.answer(200, emptyMap())
    }

    private fun tokens(
        person: PretendPerson,
        nonce: String?,
        withRefreshToken: Boolean,
    ): Map<String, Any> =
        buildMap {
            val now = System.currentTimeMillis() / 1000
            val about = if (tellsOnlyWhoItIs) mapOf("sub" to person.subject) else person.claims()
            val claims = about + mapOf("iss" to issuer, "aud" to CLIENT, "iat" to now, "exp" to now + 300)
            val accessToken = "access-${UUID.randomUUID()}"
            accessTokens[accessToken] = person
            put("access_token", accessToken)
            put("token_type", "Bearer")
            put("expires_in", 300)
            put("id_token", writeIdToken(if (nonce == null) claims else claims + ("nonce" to nonce)))
            if (givesRefreshTokens && withRefreshToken) {
                val token = "refresh-${UUID.randomUUID()}"
                refreshTokens[token] = person.subject
                put("refresh_token", token)
            }
        }

    private fun isTheClient(
        exchange: HttpExchange,
        form: Map<String, String>,
    ): Boolean {
        val header = exchange.requestHeaders.getFirst("Authorization")
        val secret = form["client_secret"]
        return when (secretIsSent) {
            SecretIsSent.IN_HEADER -> header == basicAuthorization() && secret == null
            SecretIsSent.IN_FORM -> header == null && form["client_id"] == CLIENT && secret == SECRET
            SecretIsSent.NEVER -> header == null && form["client_id"] == CLIENT && secret == null
        }
    }

    private fun basicAuthorization(): String =
        "Basic " + Base64.getEncoder().encodeToString("$CLIENT:$SECRET".toByteArray())

    private fun form(exchange: HttpExchange): Map<String, String> =
        query(String(exchange.requestBody.readAllBytes()))

    private fun HttpExchange.answer(
        status: Int,
        body: Map<String, Any>,
    ) {
        val bytes = Answer.mapper.writeValueAsBytes(body)
        responseHeaders.set("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    companion object {

        const val CLIENT = "kortopia-in-moss-hollow"
        const val SECRET = "only-for-the-tests"

        /** What the server is told that it is called from outside. Nothing is ever sent there. */
        const val PUBLIC_URL = "https://cards.example.org"

        fun query(text: String): Map<String, String> =
            text.split('&')
                .filter { '=' in it }
                .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
    }
}
