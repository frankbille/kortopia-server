package dk.frankbille.kortopia.contract.provider

import dk.frankbille.kortopia.contract.http.Answer
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Signs what the [PretendProvider] says about somebody, with a key of its own (RS256). */
class ProviderSignature {

    private val keys = KeyPairGenerator.getInstance("RSA")
        .apply { initialize(2048) }
        .generateKeyPair()

    /** As a JSON Web Key. */
    fun publicKey(): Map<String, String> {
        val key = keys.public as RSAPublicKey
        return mapOf(
            "kty" to "RSA",
            "use" to "sig",
            "alg" to "RS256",
            "kid" to KEY_ID,
            "n" to number(key.modulus),
            "e" to number(key.publicExponent),
        )
    }

    /** As a JSON Web Token. */
    fun sign(claims: Map<String, Any>): String {
        val content = content("RS256", claims)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(content.toByteArray())
            sign()
        }
        return content + "." + base64(signature)
    }

    /** A token that says it needs no signature. */
    fun unsigned(claims: Map<String, Any>): String =
        content("none", claims) + "."

    /** A token signed with something both sides know, such as the client's secret, and not with the key. */
    fun signWithSecret(
        claims: Map<String, Any>,
        secret: String,
    ): String {
        val content = content("HS256", claims)
        val signature = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(secret.toByteArray(), algorithm))
            doFinal(content.toByteArray())
        }
        return content + "." + base64(signature)
    }

    private fun content(
        algorithm: String,
        claims: Map<String, Any>,
    ): String =
        json(mapOf("alg" to algorithm, "typ" to "JWT", "kid" to KEY_ID)) + "." + json(claims)

    private fun json(value: Map<String, Any>): String =
        base64(Answer.mapper.writeValueAsBytes(value))

    private fun number(value: BigInteger): String =
        base64(value.toByteArray().dropWhile { it == 0.toByte() }.toByteArray())

    private fun base64(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private companion object {

        const val KEY_ID = "moss"
    }
}
