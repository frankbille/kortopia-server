package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.Passwords
import dk.frankbille.kortopia.server.Settings
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.invalid
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseCookie
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.CookieValue
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

data class SignIn(val login: String, val password: String, val device: String)
data class SignUp(val username: String, val email: String?, val password: String, val device: String)
data class ProviderCodeSignIn(val code: String, val verifier: String, val device: String)
data class SessionAnswer(val key: String, val expiresAt: Long, val user: Me)

@RestController
@RequestMapping("/api/v1/auth")
class SignInApi(
    private val users: Users,
    private val sessions: Sessions,
    private val passwords: Passwords,
    private val attempts: Attempts,
    private val providers: Providers,
    private val settings: Settings,
) {
    @PostMapping("/sign-in")
    fun signIn(@RequestBody body: SignIn, request: HttpServletRequest): SessionAnswer {
        if (body.login.length > 254 || body.password.length > Passwords.LONGEST) throw wrong()
        checkDevice(body.device)
        val login = Users.key(body.login)
        val limits = attempts.signIn(login, request.address())
        attempts.begin(*limits)
        val user = users.byLogin(body.login)
        val right = passwords.matches(body.password, user?.passwordHash) // also without a user, so that it takes as long
        if (user == null || !right || user.disabled) throw wrong()
        attempts.signedIn(login, request.address(), limits)
        return begin(user, body.device)
    }

    @PostMapping("/sign-up")
    fun signUp(@RequestBody body: SignUp, request: HttpServletRequest): SessionAnswer {
        if (!settings.signUp) throw ApiException(HttpStatus.FORBIDDEN, "sign_up_off", "An administrator has to make a user for you")
        checkDevice(body.device)
        attempts.begin(Attempts.signUp(request.address()))
        return begin(users.create(body.username, body.email, body.password, administrator = false, emailTrusted = false), body.device)
    }

    @PostMapping("/renew")
    fun renew(@AuthenticationPrincipal me: SignedIn): SessionAnswer {
        val key = sessions.renew(me.sessionId)
        return SessionAnswer(key.key, key.expiresAt, users.me(me))
    }

    @PostMapping("/sign-out")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun signOut(@AuthenticationPrincipal me: SignedIn) {
        sessions.end(me.userId, me.sessionId)
    }

    @GetMapping("/oidc/{provider}/start")
    fun start(@PathVariable provider: String, @RequestParam challenge: String, @RequestParam state: String, request: HttpServletRequest): ResponseEntity<Unit> {
        if (!challenge.matches(Regex("[A-Za-z0-9_-]{43}"))) throw invalid("The challenge must be a SHA-256 as base64url")
        if (state.length !in 16..200) throw invalid("The state must have 16 to 200 characters")
        attempts.begin(Attempts.provider(request.address()))
        val start = providers.start(provider, challenge, state)
        return ResponseEntity.status(HttpStatus.FOUND).location(start.url).header(HttpHeaders.SET_COOKIE, cookie(start.browser, Duration.ofMinutes(10))).build()
    }

    @GetMapping("/oidc/{provider}/callback")
    fun callback(
        @PathVariable provider: String, @RequestParam state: String?, @RequestParam code: String?, @RequestParam error: String?, @RequestParam iss: String?,
        @CookieValue(COOKIE) browser: String?,
    ): ResponseEntity<Unit> {
        val app = providers.callback(provider, state, code, error, iss, browser)
        return ResponseEntity.status(HttpStatus.FOUND).location(app).header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build()
    }

    @PostMapping("/oidc/finish")
    fun finish(@RequestBody body: ProviderCodeSignIn, request: HttpServletRequest): SessionAnswer {
        checkDevice(body.device)
        attempts.begin(Attempts.provider(request.address()))
        return begin(providers.userOf(providers.finish(body.code, body.verifier), users), body.device)
    }

    private fun begin(user: User, device: String): SessionAnswer {
        val key = sessions.begin(user, device) ?: throw wrong()
        return SessionAnswer(key.key, key.expiresAt, users.me(user))
    }

    private fun cookie(value: String, age: Duration): String = ResponseCookie.from(COOKIE, value).path("/api/v1/auth/oidc").httpOnly(true)
        .secure(settings.publicUrl.startsWith("https:")).sameSite("Lax").maxAge(age).build().toString() // Lax: the provider's page sends the browser back here

    private fun checkDevice(device: String) {
        if (device.isBlank() || device.length > 100) throw invalid("The device needs a name of at most 100 characters")
    }

    /** One answer for everything, so that it doesn't tell which users there are. */
    private fun wrong() = ApiException(HttpStatus.UNAUTHORIZED, "wrong_login", "The username or the password is wrong")

    private companion object {
        const val COOKIE = "kortopia-sign-in"
    }
}
