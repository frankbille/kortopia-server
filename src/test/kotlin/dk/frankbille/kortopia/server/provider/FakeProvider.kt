package dk.frankbille.kortopia.server.provider

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.PlainJWT
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.key.Keys
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * A small OpenID Connect provider, with a person in it. It checks what the server sends, and can be told to misbehave.
 *
 * @param refreshes does it know `offline_access`, and give refresh tokens? They are good for one use
 */
class FakeProvider(
    private val refreshes: Boolean = false,
) : AutoCloseable {

    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val issuer = "http://127.0.0.1:${http.address.port}"
    val key: RSAKey = RSAKeyGenerator(2048).keyID("one").generate()

    /** What the token says about the person, on top of the ordinary fields. */
    var claims: Map<String, Any?> =
        mapOf(
            "sub" to "person-1",
            "email" to "mira@example.org",
            "email_verified" to true,
            "preferred_username" to "mira",
        )
        set(value) {
            field = value
            people[value["sub"].toString()] = value
        }

    /** Everybody it has heard of. When it is asked again, it answers about the one whose token it is. */
    private val people = ConcurrentHashMap<String, Map<String, Any?>>()

    /** Whose token it is. Taken out when it is used. */
    val tokens = ConcurrentHashMap<String, String>()
    val used: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val revoked = CopyOnWriteArrayList<String>()

    /** Tokens that came a second time. */
    val twice = CopyOnWriteArrayList<String>()

    /** What it was asked again, as it came. */
    val again = CopyOnWriteArrayList<String>()

    /** What it says to everybody who is asked about, instead of what is right: the status and the body. */
    var says: Pair<Int, Any>? = null

    /** Takes a used token again, as Pocket ID does for a minute. */
    var grace = false

    /** Is run before a refresh token is looked up. */
    var beforeLooking: () -> Unit = {}

    /** Is run before it answers, as to be slow. Afterwards it sends nothing if this is false. */
    var beforeAnswering: () -> Boolean = { true }
    var userInfo: Map<String, Any?>? = null
    var signer: (JWTClaimsSet) -> String = { sign(it, key) }
    var changed: (JWTClaimsSet.Builder) -> Unit = {}
    val received = mutableListOf<Map<String, String>>()

    /** The scopes the server asked for the last time. */
    var scopes = emptyList<String>()
    private var nonce = ""
    private var challenge = ""

    init {
        http.createContext("/.well-known/openid-configuration") {
            it.json(
                mapOf(
                    "issuer" to issuer,
                    "authorization_endpoint" to "$issuer/authorize",
                    "token_endpoint" to "$issuer/token",
                    "jwks_uri" to "$issuer/keys",
                    "userinfo_endpoint" to "$issuer/me",
                    "response_types_supported" to listOf("code"),
                    "subject_types_supported" to listOf("public"),
                    "id_token_signing_alg_values_supported" to listOf("RS256"),
                    "token_endpoint_auth_methods_supported" to listOf("client_secret_basic", "none"),
                ) +
                    if (refreshes) {
                        mapOf(
                            "scopes_supported" to listOf("openid", "offline_access"),
                            "revocation_endpoint" to "$issuer/revoke",
                        )
                    } else {
                        emptyMap()
                    },
            )
        }
        http.createContext("/keys") { it.json(JWKSet(key.toPublicJWK()).toJSONObject()) }
        http.createContext("/me") { it.json(userInfo ?: mapOf("sub" to claims["sub"])) }
        http.createContext("/token") {
            val form = parse(String(it.requestBody.readAllBytes()))
            if (form["grant_type"] == "refresh_token") return@createContext again(it, form.getValue("refresh_token"))
            received += form + mapOf("authorization" to (it.requestHeaders.getFirst("Authorization") ?: ""))
            if (form["code"] != CODE ||
                Keys.hash(form["code_verifier"] ?: "") != challenge
            ) {
                return@createContext it.json(
                    mapOf("error" to "invalid_grant"),
                    400,
                )
            }
            it.json(answer(claims, nonce))
        }
        http.createContext("/revoke") {
            val token = parse(String(it.requestBody.readAllBytes())).getValue("token")
            tokens.remove(token)
            revoked += token
            it.json(emptyMap<String, String>())
        }
        http.executor = Executors.newVirtualThreadPerTaskExecutor()
        http.start()
    }

    private fun answer(
        claims: Map<String, Any?>,
        nonce: String?,
    ): Map<String, Any> {
        val now = System.currentTimeMillis()
        val token =
            JWTClaimsSet
                .Builder()
                .issuer(issuer)
                .audience(CLIENT)
                .issueTime(Date(now))
                .expirationTime(
                    Date(now + 300_000),
                ).claim("nonce", nonce)
        claims.forEach(token::claim)
        changed(token)
        // Only when it was asked for at the sign-in, and always when it is refreshed.
        val refresh =
            if (refreshes &&
                (nonce == null || "offline_access" in scopes)
            ) {
                mapOf("refresh_token" to "refresh-${UUID.randomUUID()}".also { tokens[it] = claims["sub"].toString() })
            } else {
                emptyMap()
            }
        return mapOf(
            "access_token" to "at",
            "token_type" to "Bearer",
            "expires_in" to 300,
            "id_token" to signer(token.build()),
        ) +
            refresh
    }

    private fun again(
        exchange: HttpExchange,
        token: String,
    ) {
        again += token
        says?.let { (status, body) -> return exchange.json(body, status) }
        beforeLooking()
        if (token in used) twice += token
        val person = (if (grace) tokens[token] else tokens.remove(token))?.let(people::get)
        used += token
        if (!beforeAnswering()) return exchange.close()
        when {
            person == null || person["disabled"] == true -> exchange.json(mapOf("error" to "invalid_grant"), 400)
            person["denied"] == true -> exchange.json(mapOf("error" to "access_denied"), 403)
            else -> exchange.json(answer(person, null))
        }
    }

    /** The person signs in on the provider's page. Returns the query the browser is sent back with. */
    fun approve(authorize: String): Map<String, String> {
        check(authorize.startsWith("$issuer/authorize?")) { authorize }
        val query = parse(authorize.substringAfter('?'))
        check(
            query["client_id"] == CLIENT &&
                query["response_type"] == "code" &&
                query["code_challenge_method"] == "S256",
        ) {
            authorize
        }
        scopes = query["scope"]!!.split(' ')
        nonce = query["nonce"]!!
        challenge = query["code_challenge"]!!
        return mapOf("code" to CODE, "state" to query["state"]!!)
    }

    fun sign(
        claims: JWTClaimsSet,
        key: RSAKey,
    ): String =
        SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID("one").build(), claims)
            .apply {
                sign(RSASSASigner(key))
            }.serialize()

    fun unsigned(claims: JWTClaimsSet): String = PlainJWT(claims).serialize()

    /** The old trick: signed with the public key, or the client's secret, as if it were a password. */
    fun signedWithSecret(claims: JWTClaimsSet): String =
        SignedJWT(
            JWSHeader(JWSAlgorithm.HS256),
            claims,
        ).apply { sign(MACSigner(key.toRSAPublicKey().encoded)) }.serialize()

    private fun HttpExchange.json(
        body: Any,
        status: Int = 200,
    ) {
        val bytes = Answer.mapper.writeValueAsBytes(body)
        responseHeaders.set("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    override fun close() = http.stop(0)

    companion object {

        const val CLIENT = "kortopia-test"
        const val CODE = "code-from-provider"

        fun parse(query: String): Map<String, String> =
            query.split('&').filter { '=' in it }.associate {
                it.substringBefore('=') to
                    URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8)
            }
    }
}
