package dk.frankbille.kortopia.server.key

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private const val RANDOM_BYTES = 32

/**
 * Random keys. The server only keeps the checksum: 256 random bits can't be guessed from it, so it needs no slow
 * hashing.
 */
object Keys {

    // The beginning tells what a key is for, and lets tools that look for leaked keys find it.
    const val SESSION_PREFIX = "kps_"
    const val SYNC_PREFIX = "kpk_"
    const val BACKOFFICE_PREFIX = "kpb_"

    /** Longer than any key. What is longer isn't looked at. */
    const val LONGEST = 100

    private val random = SecureRandom()

    fun create(prefix: String = ""): String = prefix + encode(ByteArray(RANDOM_BYTES).also(random::nextBytes))

    fun hash(key: String): String = encode(MessageDigest.getInstance("SHA-256").digest(key.toByteArray()))

    /** Takes as long whether they are the same or not. */
    fun isSame(
        key: String,
        other: String,
    ): Boolean = MessageDigest.isEqual(key.toByteArray(), other.toByteArray())

    private fun encode(bytes: ByteArray): String =
        Base64
            .getUrlEncoder()
            .withoutPadding()
            .encodeToString(bytes)
}
