package dk.frankbille.kortopia.server.users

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
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Date

/** A small OpenID Connect provider, with a person in it. It checks what the server sends, and can be told to misbehave. */
class FakeProvider : AutoCloseable {
    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val issuer = "http://127.0.0.1:${http.address.port}"
    val key: RSAKey = RSAKeyGenerator(2048).keyID("one").generate()

    /** What the token says about the person, on top of the ordinary fields. */
    var claims: Map<String, Any?> = mapOf("sub" to "person-1", "email" to "mira@example.org", "email_verified" to true, "preferred_username" to "mira")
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
                    "issuer" to issuer, "authorization_endpoint" to "$issuer/authorize", "token_endpoint" to "$issuer/token", "jwks_uri" to "$issuer/keys",
                    "userinfo_endpoint" to "$issuer/me", "response_types_supported" to listOf("code"), "subject_types_supported" to listOf("public"),
                    "id_token_signing_alg_values_supported" to listOf("RS256"), "token_endpoint_auth_methods_supported" to listOf("client_secret_basic", "none"),
                ),
            )
        }
        http.createContext("/keys") { it.json(JWKSet(key.toPublicJWK()).toJSONObject()) }
        http.createContext("/me") { it.json(userInfo ?: mapOf("sub" to claims["sub"])) }
        http.createContext("/token") {
            val form = parse(String(it.requestBody.readAllBytes()))
            received += form + mapOf("authorization" to (it.requestHeaders.getFirst("Authorization") ?: ""))
            if (form["code"] != CODE || Keys.hash(form["code_verifier"] ?: "") != challenge) return@createContext it.json(mapOf("error" to "invalid_grant"), 400)
            val now = System.currentTimeMillis()
            val token = JWTClaimsSet.Builder().issuer(issuer).audience(CLIENT).issueTime(Date(now)).expirationTime(Date(now + 300_000)).claim("nonce", nonce)
            claims.forEach(token::claim)
            changed(token)
            it.json(mapOf("access_token" to "at", "token_type" to "Bearer", "expires_in" to 300, "id_token" to signer(token.build())))
        }
        http.start()
    }

    /** The person signs in on the provider's page. Returns the query the browser is sent back with. */
    fun approve(authorize: String): Map<String, String> {
        check(authorize.startsWith("$issuer/authorize?")) { authorize }
        val query = parse(authorize.substringAfter('?'))
        check(query["client_id"] == CLIENT && query["response_type"] == "code" && query["code_challenge_method"] == "S256") { authorize }
        scopes = query["scope"]!!.split(' ')
        nonce = query["nonce"]!!
        challenge = query["code_challenge"]!!
        return mapOf("code" to CODE, "state" to query["state"]!!)
    }

    fun sign(claims: JWTClaimsSet, key: RSAKey): String =
        SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID("one").build(), claims).apply { sign(RSASSASigner(key)) }.serialize()

    fun unsigned(claims: JWTClaimsSet): String = PlainJWT(claims).serialize()

    /** The old trick: signed with the public key, or the client's secret, as if it were a password. */
    fun signedWithSecret(claims: JWTClaimsSet): String =
        SignedJWT(JWSHeader(JWSAlgorithm.HS256), claims).apply { sign(MACSigner(key.toRSAPublicKey().encoded)) }.serialize()

    private fun HttpExchange.json(body: Any, status: Int = 200) {
        val bytes = Answer.mapper.writeValueAsBytes(body)
        responseHeaders.set("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    override fun close() = http.stop(0)

    companion object {
        const val CLIENT = "kortopia-test"
        const val CODE = "code-from-provider"
        fun parse(query: String): Map<String, String> = query.split('&').filter { '=' in it }.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
    }
}
