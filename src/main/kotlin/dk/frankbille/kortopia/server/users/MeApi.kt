package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.password.PasswordRules
import dk.frankbille.kortopia.server.password.PasswordService
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.notFound
import jakarta.servlet.http.HttpServletRequest
import java.time.Clock
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class Me(val id: String, val username: String, val email: String?, val administrator: Boolean, val hasPassword: Boolean, val identities: List<Identity>)
data class PasswordChange(val current: String?, val new: String)
data class NewIdentity(val code: String, val verifier: String, val password: String?)
data class DeleteMe(val password: String?)
data class SessionList(val sessions: List<SessionInfo>)

fun Users.me(user: User) = Me(user.id, user.username, user.email, user.administrator, user.passwordHash != null, identities(user.id))

fun Users.me(who: SignedIn): Me = me(byId(who.userId) ?: throw ApiException(HttpStatus.UNAUTHORIZED, "not_signed_in", "Sign in first"))

@RestController
@RequestMapping("/api/v1/me")
class MeApi(
    private val users: Users,
    private val sessions: Sessions,
    private val refreshes: Refreshes,
    private val passwords: PasswordService,
    private val attempts: Attempts,
    private val providers: Providers,
    private val clock: Clock,
) {
    @GetMapping
    fun me(@AuthenticationPrincipal me: SignedIn): Me = users.me(me)

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun changePassword(@RequestBody body: PasswordChange, @AuthenticationPrincipal me: SignedIn) {
        users.setPassword(confirm(me, body.current), body.new, me.sessionId)
    }

    @GetMapping("/sessions")
    fun sessions(@AuthenticationPrincipal me: SignedIn) = SessionList(sessions.of(me.userId, me.sessionId))

    @DeleteMapping("/sessions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun endOthers(@AuthenticationPrincipal me: SignedIn) = sessions.endOthers(me.userId, me.sessionId)

    @DeleteMapping("/sessions/{session}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun end(@PathVariable session: String, @AuthenticationPrincipal me: SignedIn, request: HttpServletRequest) {
        val ended = if (session == me.sessionId) refreshes.leaving(me, request.key()!!) { sessions.end(me.userId, session) } else sessions.end(me.userId, session)
        if (!ended) throw notFound("There is no such session")
    }

    @PostMapping("/identities")
    fun addIdentity(@RequestBody body: NewIdentity, @AuthenticationPrincipal me: SignedIn, request: HttpServletRequest): Me {
        attempts.begin(Attempts.provider(request.address()))
        confirm(me, body.password) // a new way in outlives this session
        val person = providers.finish(body.code, body.verifier)
        var kept = false
        try {
            providers.link(me.userId, person)
            kept = sessions.addToken(me, request.key()!!, person)
        } finally {
            if (!kept) person.refresh?.let { refreshes.giveBack(person.provider, it) }
        }
        return users.me(me)
    }

    @DeleteMapping("/identities/{identity}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removeIdentity(@PathVariable identity: String, @AuthenticationPrincipal me: SignedIn) {
        providers.unlink(me.userId, identity)
    }

    @PostMapping("/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@RequestBody body: DeleteMe, @AuthenticationPrincipal me: SignedIn, request: HttpServletRequest) {
        val user = confirm(me, body.password)
        refreshes.leaving(me, request.key()!!) { users.delete(user.id) }
    }

    /** A phone that was left unlocked must not be enough for what can't be undone, or gives somebody a way in for good. */
    private fun confirm(me: SignedIn, password: String?): User {
        val user = users.byId(me.userId) ?: throw Users.noUser()
        if (user.passwordHash == null) {
            if (clock.millis() - me.signedInAt > 10 * 60_000) throw ApiException(HttpStatus.FORBIDDEN, "sign_in_again", "Sign in again first")
            return user
        }
        val limit = Attempts.password(user.id)
        attempts.begin(limit)
        if (password == null || password.length > PasswordRules.LONGEST || !passwords.matches(password, user.passwordHash)) {
            throw ApiException(HttpStatus.FORBIDDEN, "wrong_password", "The password is wrong")
        }
        attempts.succeeded(limit)
        return user
    }
}
