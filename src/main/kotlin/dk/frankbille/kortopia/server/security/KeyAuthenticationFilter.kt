package dk.frankbille.kortopia.server.security

import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.exceptions.ProblemWriter
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.provider.MembershipCheckService
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.synckey.SyncKeyService
import dk.frankbille.kortopia.server.web.bearerKey
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.dao.DataAccessException
import org.springframework.http.HttpStatus
import org.springframework.security.core.Authentication
import org.springframework.transaction.TransactionException
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Finds out who asks, by the key of an app or a sync. What they may do is decided in [SecurityConfiguration].
 *
 * Not a bean: Spring Boot would also run it outside those rules.
 */
class KeyAuthenticationFilter(
    private val sessionService: SessionService,
    private val membershipCheckService: MembershipCheckService,
    private val syncKeyService: SyncKeyService,
    private val problemWriter: ProblemWriter,
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val key = request.bearerKey()
        val authentication =
            try {
                key?.let(::authenticate)
            } catch (_: DataAccessException) {
                return answerUnavailable(response)
            } catch (_: TransactionException) {
                return answerUnavailable(response)
            }
        authentication?.let(::useForThisRequest)
        filterChain.doFilter(request, response)
    }

    private fun authenticate(key: String): Authentication? =
        when {
            key.length > Keys.LONGEST -> null
            key.startsWith(Keys.SESSION_PREFIX) -> authenticateUser(key)
            key.startsWith(Keys.SYNC_PREFIX) -> authenticateSync(key)
            else -> null
        }

    private fun authenticateUser(key: String): Authentication? {
        val signedInUser = sessionService.authenticate(key) ?: return null
        membershipCheckService.checkIfDue(signedInUser, key)
        return if (signedInUser.isAdministrator) {
            createAuthentication(signedInUser, Authorities.USER, Authorities.ADMINISTRATOR)
        } else {
            createAuthentication(signedInUser, Authorities.USER)
        }
    }

    private fun authenticateSync(key: String): Authentication? =
        syncKeyService
            .authenticate(key)
            ?.let { createAuthentication(it, Authorities.SYNC) }

    /** Not a 401: the app would think that it is signed out. */
    private fun answerUnavailable(response: HttpServletResponse) =
        problemWriter.write(
            response,
            HttpStatus.SERVICE_UNAVAILABLE,
            ErrorCode.UNAVAILABLE,
            "The database can't be reached right now",
        )
}
