package dk.frankbille.kortopia.server.backoffice.signin

import dk.frankbille.kortopia.server.attemptlimit.AttemptLimit
import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.provider.ProviderSignInService
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.session.BackofficeCookies
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.BackofficeSignInProblem
import dk.frankbille.kortopia.server.session.backofficeSignInPage
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.signin.ProviderSignInController
import dk.frankbille.kortopia.server.web.clientAddress
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import java.net.URI
import java.time.Duration

private const val FETCH_SITE_HEADER = "Sec-Fetch-Site"
private val SIGN_IN_COOKIE_LASTS = Duration.ofMinutes(10)

/**
 * Into the backoffice and out again. The way back from the provider is [ProviderSignInController], the same as for the
 * app.
 */
@Controller
@RequestMapping(BACKOFFICE)
class SignInPageController(
    private val properties: KortopiaProperties,
    private val providerSignInService: ProviderSignInService,
    private val attemptLimitService: AttemptLimitService,
    private val backofficeSessionService: BackofficeSessionService,
    private val backofficeCookies: BackofficeCookies,
) {

    @GetMapping("/sign-in")
    fun showSignIn(
        @AuthenticationPrincipal administrator: BackofficeAdministrator?,
        @RequestParam problem: String?,
    ): ModelAndView {
        if (administrator != null) {
            return ModelAndView("redirect:$BACKOFFICE")
        }
        val page =
            SignInPage(
                providers =
                    properties.backofficeProviders.map { (id, provider) ->
                        ProviderButton("$BACKOFFICE/sign-in/$id", provider.name.ifBlank { id })
                    },
                // Only what is known here is shown, never the text of the address.
                problem = BackofficeSignInProblem.entries.firstOrNull { it.parameter == problem },
            )
        return ModelAndView("backoffice/sign-in", "page", page)
    }

    @GetMapping("/sign-in/{provider}")
    fun startSignIn(
        @PathVariable("provider") providerId: String,
        request: HttpServletRequest,
    ): ResponseEntity<Unit> {
        if (isFromAnotherSite(request)) {
            return redirectTo(backofficeSignInPage()).build()
        }
        attemptLimitService.beginAttempt(AttemptLimit.ofBackofficeSignInsFrom(request.clientAddress()))
        val start = providerSignInService.startBackofficeSignIn(providerId)
        return redirectTo(start.address)
            .header(HttpHeaders.SET_COOKIE, backofficeCookies.signIn.write(start.browser, SIGN_IN_COOKIE_LASTS))
            .build()
    }

    @PostMapping("/sign-out")
    fun signOut(
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ResponseEntity<Unit> {
        backofficeSessionService.endSession(administrator.sessionId)
        return redirectTo(backofficeSignInPage())
            .header(HttpHeaders.SET_COOKIE, backofficeCookies.session.clear())
            .build()
    }

    /**
     * Another site can't use up the attempts of this address, or begin something here. A browser that doesn't say where
     * it comes from is let through.
     */
    private fun isFromAnotherSite(request: HttpServletRequest): Boolean =
        request.getHeader(FETCH_SITE_HEADER) !in setOf(null, "same-origin", "none")

    private fun redirectTo(address: URI): ResponseEntity.BodyBuilder =
        ResponseEntity
            .status(HttpStatus.SEE_OTHER)
            .location(address)
}
