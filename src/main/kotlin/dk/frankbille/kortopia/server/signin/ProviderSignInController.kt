package dk.frankbille.kortopia.server.signin

import dk.frankbille.kortopia.server.provider.ProviderAnswer
import dk.frankbille.kortopia.server.provider.ProviderSignInService
import dk.frankbille.kortopia.server.provider.SignInDestination
import dk.frankbille.kortopia.server.provider.UnknownSignInException
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.session.BackofficeCookies
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.BackofficeSignInProblem
import dk.frankbille.kortopia.server.session.backofficeSignInPage
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.web.clientAddress
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseCookie
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.CookieValue
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.time.Duration

private const val COOKIE = "kortopia-sign-in"
private val TIME_AT_PROVIDER = Duration.ofMinutes(10)

/** The two addresses that the browser goes through. The backoffice uses the second one too. */
@RestController
@RequestMapping("/api/v1/auth/oidc/{provider}")
class ProviderSignInController(
    private val providerSignInService: ProviderSignInService,
    private val backofficeCookies: BackofficeCookies,
    private val properties: KortopiaProperties,
) {

    @GetMapping("/start")
    fun startSignIn(
        @PathVariable("provider") providerId: String,
        @RequestParam challenge: String,
        @RequestParam state: String,
        request: HttpServletRequest,
    ): ResponseEntity<Unit> {
        val start = providerSignInService.startSignIn(providerId, challenge, state, request.clientAddress())
        return redirectTo(start.address, createCookie(start.browser, TIME_AT_PROVIDER))
    }

    @GetMapping("/callback")
    fun handleAnswer(
        @PathVariable("provider") providerId: String,
        @RequestParam state: String?,
        @RequestParam code: String?,
        @RequestParam error: String?,
        @RequestParam("iss") issuer: String?,
        @CookieValue(COOKIE) appBrowser: String?,
        request: HttpServletRequest,
    ): ResponseEntity<Unit> {
        val answer = ProviderAnswer(state, code, error, issuer)
        val backofficeBrowser = backofficeCookies.signIn.read(request)
        val destination =
            try {
                providerSignInService.handleAnswer(providerId, answer, appBrowser, backofficeBrowser)
            } catch (exception: UnknownSignInException) {
                // Somebody who can only have come from the backoffice gets its page, and not an answer for programs.
                if (backofficeBrowser == null || appBrowser != null) {
                    throw exception
                }
                SignInDestination.BackofficeSignIn(BackofficeSignInProblem.AGAIN)
            }
        // Nowhere else than to the app's address in the settings, or to these two pages of our own.
        return when (destination) {
            is SignInDestination.App -> {
                redirectTo(destination.address, createCookie("", Duration.ZERO))
            }

            is SignInDestination.Backoffice -> {
                redirectTo(
                    URI(BACKOFFICE),
                    backofficeCookies.signIn.clear(),
                    backofficeCookies.session.write(destination.key, BackofficeSessionService.LIFETIME),
                )
            }

            is SignInDestination.BackofficeSignIn -> {
                redirectTo(backofficeSignInPage(destination.problem), backofficeCookies.signIn.clear())
            }
        }
    }

    private fun redirectTo(
        address: URI,
        vararg cookies: String,
    ): ResponseEntity<Unit> =
        ResponseEntity
            .status(HttpStatus.FOUND)
            .location(address)
            .header(HttpHeaders.SET_COOKIE, *cookies)
            .build()

    private fun createCookie(
        value: String,
        lifetime: Duration,
    ): String =
        ResponseCookie
            .from(COOKIE, value)
            .path("/api/v1/auth/oidc")
            .httpOnly(true)
            .secure(properties.isHttps)
            // The provider's page sends the browser back here.
            .sameSite("Lax")
            .maxAge(lifetime)
            .build()
            .toString()
}
