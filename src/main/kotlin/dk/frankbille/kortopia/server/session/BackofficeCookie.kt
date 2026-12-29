package dk.frankbille.kortopia.server.session

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseCookie
import java.time.Duration

class BackofficeCookie(
    name: String,
    private val isSecure: Boolean,
) {

    private val name = if (isSecure) "__Host-$name" else name

    fun read(request: HttpServletRequest): String? =
        request.cookies
            ?.firstOrNull { it.name == name }
            ?.value
            ?.ifEmpty { null }

    /** The header that sets it. */
    fun write(
        value: String,
        lifetime: Duration,
    ): String =
        ResponseCookie
            .from(name, value)
            .path("/")
            .httpOnly(true)
            .secure(isSecure)
            .sameSite("Lax")
            .maxAge(lifetime)
            .build()
            .toString()

    /** The header that takes it away. */
    fun clear(): String = write("", Duration.ZERO)
}
