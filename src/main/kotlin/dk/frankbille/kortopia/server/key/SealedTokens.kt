package dk.frankbille.kortopia.server.key

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val KEY_BYTES = 32
private const val START_BYTES = 12
private const val TAG_BITS = 128

/**
 * Keeps a provider's refresh token so that the database, or a backup of it, isn't enough to read it. What opens it is a
 * key that only the phone has (or, for the two minutes until the sign-in is finished, the code that only the app gets).
 * The database has a checksum of that key, and the key can't be found from it.
 *
 * A session's token is locked with a key of its own, and that one with the session's key. When the session's key is
 * renewed there are two keys for a while, and the token changes about every hour: this way each can change without the
 * other.
 */
object SealedTokens {

    private val random = SecureRandom()

    fun createKey(): ByteArray = ByteArray(KEY_BYTES).also(random::nextBytes)

    /** @param about what it belongs to. Moved to another row, it can't be opened */
    fun seal(
        content: ByteArray,
        key: ByteArray,
        about: String,
    ): String {
        val start = ByteArray(START_BYTES).also(random::nextBytes)
        val sealed = createCipher(Cipher.ENCRYPT_MODE, key, start, about).doFinal(content)
        return Base64.getEncoder().encodeToString(start + sealed)
    }

    /** Null if it is another key, or it was changed. */
    fun open(
        sealed: String,
        key: ByteArray,
        about: String,
    ): ByteArray? =
        try {
            val bytes = Base64.getDecoder().decode(sealed)
            val cipher = createCipher(Cipher.DECRYPT_MODE, key, bytes.copyOf(START_BYTES), about)
            cipher.doFinal(bytes, START_BYTES, bytes.size - START_BYTES)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    /** From a key or a code, which has 256 random bits. Nothing like the checksum that is in the database. */
    fun deriveKey(secret: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
        return mac.doFinal("kortopia: refresh token".toByteArray())
    }

    private fun createCipher(
        mode: Int,
        key: ByteArray,
        start: ByteArray,
        about: String,
    ): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, start))
        cipher.updateAAD(about.toByteArray())
        return cipher
    }
}
