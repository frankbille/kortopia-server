package dk.frankbille.kortopia.server.users

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Text that must never be in a log or an answer. */
class Secret(val value: String) {
    override fun toString() = "(secret)"
}

/**
 * Keeps a provider's refresh token so that the database, or a backup of it, isn't enough to read it. What opens it is a key that only the phone has (or, for
 * the two minutes until the sign-in is finished, the code that only the app gets). The database has a checksum of that key, and the key can't be found from it.
 *
 * A session's token is locked with a key of its own, and that one with the session's key. When the session's key is renewed there are two keys for a while, and
 * the token changes about every hour: this way each can change without the other.
 */
object SealedTokens {
    private val random = SecureRandom()

    fun newKey(): ByteArray = ByteArray(32).also(random::nextBytes)

    /** @param about what it belongs to. Moved to another row, it can't be opened */
    fun seal(content: ByteArray, key: ByteArray, about: String): String {
        val start = ByteArray(12).also(random::nextBytes)
        return Base64.getEncoder().encodeToString(start + cipher(Cipher.ENCRYPT_MODE, key, start, about).doFinal(content))
    }

    /** Null if it is another key, or it was changed. */
    fun open(sealed: String, key: ByteArray, about: String): ByteArray? = try {
        val bytes = Base64.getDecoder().decode(sealed)
        cipher(Cipher.DECRYPT_MODE, key, bytes.copyOf(12), about).doFinal(bytes, 12, bytes.size - 12)
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** From a key or a code, which has 256 random bits. Nothing like the checksum that is in the database. */
    fun keyFrom(secret: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }.doFinal("kortopia: refresh token".toByteArray())

    private fun cipher(mode: Int, key: ByteArray, start: ByteArray, about: String) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, start))
        updateAAD(about.toByteArray())
    }
}
