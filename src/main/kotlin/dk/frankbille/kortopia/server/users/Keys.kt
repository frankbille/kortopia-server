package dk.frankbille.kortopia.server.users

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Random keys. The server only keeps the checksum: 256 random bits can't be guessed from it, so it needs no slow hashing. */
object Keys {
    /** The beginning tells what a key is for, and lets tools that look for leaked keys find it. */
    const val SESSION = "kps_"
    const val SYNC = "kpk_"
    const val BACKOFFICE = "kpb_"

    private val random = SecureRandom()

    fun new(prefix: String = ""): String = prefix + base64(ByteArray(32).also(random::nextBytes))

    fun hash(key: String): String = base64(MessageDigest.getInstance("SHA-256").digest(key.toByteArray()))

    fun same(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    private fun base64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
