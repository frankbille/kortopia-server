package dk.frankbille.kortopia.server.security

import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.session.BackofficeCookies
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.security.web.csrf.CsrfTokenRepository
import org.springframework.security.web.csrf.DefaultCsrfToken

/**
 * The token in each form of the backoffice. Nothing is stored: only somebody who has the session's key can work the
 * token out, and another site has neither.
 */
class CsrfTokenOfSession(
    private val backofficeCookies: BackofficeCookies,
) : CsrfTokenRepository {

    override fun loadToken(request: HttpServletRequest): CsrfToken? =
        backofficeCookies.session
            .read(request)
            ?.let { createToken(Keys.hash("form token of $it")) }

    /** Without a session: one that nobody can know, so nothing is let through. */
    override fun generateToken(request: HttpServletRequest): CsrfToken = createToken(Keys.create())

    override fun saveToken(
        token: CsrfToken?,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) {
        // It is worked out again the next time.
    }

    private fun createToken(value: String) = DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", value)
}
