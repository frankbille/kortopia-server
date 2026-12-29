package dk.frankbille.kortopia.server.web

import java.security.MessageDigest

private const val CHECKSUM_LENGTH = 20

/** A weak ETag from everything that changes when the answer does. */
fun weakEntityTag(vararg parts: Any): String {
    val checksum = sha256(parts.joinToString("|").toByteArray())
    return "W/\"${checksum.take(CHECKSUM_LENGTH)}\""
}

fun sha256(bytes: ByteArray): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(bytes)
        .toHexString()
