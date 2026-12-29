package dk.frankbille.kortopia.server.web

import jakarta.servlet.http.HttpServletRequest
import java.net.InetAddress

private const val BEARER = "Bearer "
private const val BYTES_OF_IPV6 = 16
private const val BYTES_OF_A_HOME = 8

/** What the app or the sync shows to say who it is. */
fun HttpServletRequest.bearerKey(): String? =
    getHeader("Authorization")
        ?.takeIf { it.startsWith(BEARER, ignoreCase = true) }
        ?.substring(BEARER.length)
        ?.trim()

/** Who is asking, for limits. A home with IPv6 has a whole /64, so that is what counts. */
fun HttpServletRequest.clientAddress(): String {
    val bytes =
        runCatching { InetAddress.ofLiteral(remoteAddr).address }
            .getOrElse { return remoteAddr }
    if (bytes.size != BYTES_OF_IPV6) {
        return remoteAddr
    }
    return bytes
        .take(BYTES_OF_A_HOME)
        .joinToString("") { "%02x".format(it) }
}
