package dk.frankbille.kortopia.server.security

import dk.frankbille.kortopia.server.session.BackofficeCookies
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Finds out who asks, by the cookie of the backoffice.
 *
 * Not a bean: Spring Boot would also run it outside the rules in [SecurityConfiguration].
 */
class BackofficeAuthenticationFilter(
    private val backofficeSessionService: BackofficeSessionService,
    private val backofficeCookies: BackofficeCookies,
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        backofficeCookies.session
            .read(request)
            ?.let(backofficeSessionService::authenticate)
            ?.let { useForThisRequest(createAuthentication(it, Authorities.BACKOFFICE_ADMINISTRATOR)) }
        filterChain.doFilter(request, response)
    }
}
