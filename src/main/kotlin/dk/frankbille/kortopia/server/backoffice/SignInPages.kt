package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.users.Administrator
import dk.frankbille.kortopia.server.users.Attempts
import dk.frankbille.kortopia.server.users.BACKOFFICE
import dk.frankbille.kortopia.server.users.BackofficeCookies
import dk.frankbille.kortopia.server.users.BackofficeSessions
import dk.frankbille.kortopia.server.users.Providers
import dk.frankbille.kortopia.server.users.SignInProblem
import dk.frankbille.kortopia.server.users.address
import dk.frankbille.kortopia.server.users.signInPage
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import java.net.URI
import java.time.Duration

data class ProviderButton(val address: String, val name: String)

/** Into the backoffice and out again. The way back from the provider is [dk.frankbille.kortopia.server.users.SignInApi.callback], the same as for the app. */
@Controller
@RequestMapping(BACKOFFICE)
class SignInPages(
    private val settings: KortopiaProperties, private val providers: Providers, private val attempts: Attempts, private val sessions: BackofficeSessions,
    private val cookies: BackofficeCookies,
) {
    @GetMapping("/sign-in")
    fun signIn(@AuthenticationPrincipal me: Administrator?, @RequestParam problem: String?, model: Model): String {
        if (me != null) return "redirect:$BACKOFFICE"
        model.addAttribute("providers", settings.backofficeProviders.map { (id, it) -> ProviderButton("$BACKOFFICE/sign-in/$id", it.name.ifBlank { id }) })
        // Only what is known here is shown, never the text of the address.
        model.addAttribute("problem", SignInProblem.entries.firstOrNull { signInPage(it).query == "problem=$problem" }?.let(::explain))
        return "backoffice/sign-in"
    }

    @GetMapping("/sign-in/{provider}")
    fun start(@PathVariable provider: String, request: HttpServletRequest): ResponseEntity<Unit> {
        // Another site can't use up the attempts of this address, or begin something here. A browser that doesn't say where it comes from is let through.
        if (request.getHeader("Sec-Fetch-Site") !in setOf(null, "same-origin", "none")) return to(signInPage()).build()
        attempts.begin(Attempts.backoffice(request.address()))
        val start = providers.startBackoffice(provider)
        return to(start.url).header(HttpHeaders.SET_COOKIE, cookies.signIn.write(start.browser, Duration.ofMinutes(10))).build()
    }

    @PostMapping("/sign-out")
    fun signOut(@AuthenticationPrincipal me: Administrator): ResponseEntity<Unit> {
        sessions.end(me.sessionId)
        return to(signInPage()).header(HttpHeaders.SET_COOKIE, cookies.session.clear()).build()
    }

    private fun to(address: URI) = ResponseEntity.status(HttpStatus.SEE_OTHER).location(address)

    private fun explain(problem: SignInProblem): String = when (problem) {
        SignInProblem.CANCELLED -> "The sign-in was cancelled."
        SignInProblem.FAILED -> "The sign-in didn't work. Try again. If it keeps happening, the server's log says why."
        SignInProblem.AGAIN -> "That took too long, or it was begun in another browser. Try again."
        SignInProblem.NOT_ADMINISTRATOR -> "You don't have access to the backoffice. It is only for this server's administrators."
        SignInProblem.NO_GROUPS -> "The provider didn't say which groups you are in, so you can't be let in. Allow it to share your groups. " +
            "If it didn't ask, the server's settings for groups aren't right."
        SignInProblem.ENDED -> "Your session has ended. Sign in again."
    }
}
