package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Component
import java.net.URI
import java.time.Duration

/** Where the backoffice is. */
const val BACKOFFICE = "/backoffice"

fun signInPage(problem: SignInProblem? = null) = URI("$BACKOFFICE/sign-in" + (problem?.let { "?problem=" + it.name.lowercase().replace('_', '-') } ?: ""))

/**
 * The backoffice's two cookies: one for the browser that began a sign-in, and one for the session.
 *
 * Scripts can't read them. "Lax" keeps other sites from sending them along with a form or a picture, but not a site on the same domain, such as another program
 * of the owner's. So what changes something also needs a token from the page, see [Security]. `__Host-` makes the browser refuse a cookie with that name that
 * was set by another program on the same domain, or without https.
 */
@Component
class BackofficeCookies(settings: KortopiaProperties) {
    inner class Cookie(name: String) {
        private val name = if (secure) "__Host-$name" else name

        fun read(request: HttpServletRequest): String? = request.cookies?.firstOrNull { it.name == name }?.value?.ifEmpty { null }

        fun write(value: String, age: Duration): String =
            ResponseCookie.from(name, value).path("/").httpOnly(true).secure(secure).sameSite("Lax").maxAge(age).build().toString()

        fun clear() = write("", Duration.ZERO)
    }

    private val secure = settings.isHttps
    val signIn = Cookie("kortopia-backoffice-sign-in")
    val session = Cookie("kortopia-backoffice")
}
