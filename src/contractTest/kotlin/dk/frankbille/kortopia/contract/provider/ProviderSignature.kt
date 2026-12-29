package dk.frankbille.kortopia.contract.provider

import dk.frankbille.kortopia.contract.http.Answer
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64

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
        val header = mapOf("alg" to "RS256", "typ" to "JWT", "kid" to KEY_ID)
        val content = json(header) + "." + json(claims)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(content.toByteArray())
            sign()
        }
        return content + "." + base64(signature)
    }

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
