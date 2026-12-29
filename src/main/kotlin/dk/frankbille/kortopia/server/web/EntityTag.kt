package dk.frankbille.kortopia.server.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import java.security.MessageDigest

private const val CHECKSUM_LENGTH = 20

/** A weak ETag from everything that changes when the answer does. */
fun weakEntityTag(vararg parts: Any): String {
    val checksum = sha256(parts.joinToString("|").toByteArray())
    return "W/\"${checksum.take(CHECKSUM_LENGTH)}\""
}

/** Has the caller the answer with this tag already? */
fun HttpServletRequest.knows(entityTag: String): Boolean =
    getHeaders(HttpHeaders.IF_NONE_MATCH)
        .asSequence()
        .flatMap { it.split(',') }
        .map { it.trim() }
        .any { it == "*" || it.removePrefix("W/") == entityTag.removePrefix("W/") }

fun sha256(bytes: ByteArray): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(bytes)
        .toHexString()
