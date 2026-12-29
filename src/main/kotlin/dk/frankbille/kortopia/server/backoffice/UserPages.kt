package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.users.Administration
import dk.frankbille.kortopia.server.users.Administrator
import dk.frankbille.kortopia.server.users.BACKOFFICE
import dk.frankbille.kortopia.server.users.Membership
import dk.frankbille.kortopia.server.users.Sessions
import dk.frankbille.kortopia.server.users.User
import dk.frankbille.kortopia.server.users.Users
import dk.frankbille.kortopia.server.web.safeText
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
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
import java.time.Clock

/** What was just done, said on the page one is sent to. Its name is in the address, and nothing else is. */
enum class Said(val text: String) {
    TURNED_OFF("The user is turned off, and signed out everywhere."),
    TURNED_ON("The user is turned on again. They have to sign in."),
    SIGNED_OUT("The user is signed out everywhere."),
    DEVICE_SIGNED_OUT("The user is signed out on that device."),
    DELETED("The user is deleted, with their portfolio."),
    WITHDRAWN("The key is withdrawn, and no longer works."),
    FETCH_AGAIN("All apps fetch everything again the next time they sync."),
    ;

    private val key get() = name.lowercase().replace('_', '-')

    /** To [path], after something was done: so that loading the page again doesn't do it again. */
    fun at(path: String): ResponseEntity<Unit> = ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI("$path?done=$key")).build()

    companion object {
        fun of(done: String?): String? = entries.firstOrNull { it.key == done }?.text
    }
}

data class Device(val session: String, val name: String, val signedInAt: Long, val usedAt: Long)

/** Users, and what can be done with them. What must not be done is said in [Administration], and nothing is changed here without it. */
@Controller
@RequestMapping("$BACKOFFICE/users")
class UserPages(
    private val people: People, private val users: Users, private val sessions: Sessions, private val administration: Administration, private val membership: Membership,
    private val settings: KortopiaProperties, private val clock: Clock,
) {
    @GetMapping
    fun list(@RequestParam done: String?, request: HttpServletRequest, model: Model): String {
        val paging = Paging.of(request, people.count())
        model.addAttribute("people", people.list(paging.size, paging.offset))
        model.addAttribute("paging", paging)
        model.addAttribute("outsiders", people.outsiders())
        model.addAttribute("now", clock.millis())
        model.addAttribute("done", Said.of(done))
        return "backoffice/users"
    }

    @GetMapping("/{id}")
    fun one(@PathVariable id: String, @RequestParam done: String?, @AuthenticationPrincipal me: Administrator, model: Model): String {
        val user = about(id, me, model)
        val identities = users.identities(id).map { it.provider }.distinct().map { settings.providers[it]?.name?.ifBlank { null } ?: it }
        model.addAttribute("ways", (listOfNotNull("a password".takeIf { user.passwordHash != null }) + identities).joinToString(" or ").ifEmpty { "nothing yet" }.replaceFirstChar(Char::uppercase))
        model.addAttribute("createdAt", user.createdAt)
        model.addAttribute("devices", sessions.usable(id).map { Device(it.id, safeText(it.device, 100), it.signedInAt, it.lastUsedAt) })
        model.addAttribute("done", Said.of(done))
        return "backoffice/user"
    }

    @PostMapping("/{id}/turn-off")
    fun turnOff(@PathVariable id: String, @AuthenticationPrincipal me: Administrator): ResponseEntity<Unit> {
        administration.change(me, id, disabled = true)
        return Said.TURNED_OFF.at(To.user(id))
    }

    @PostMapping("/{id}/turn-on")
    fun turnOn(@PathVariable id: String, @AuthenticationPrincipal me: Administrator): ResponseEntity<Unit> {
        administration.change(me, id, disabled = false)
        return Said.TURNED_ON.at(To.user(id))
    }

    /** @param session in the form and not in the address, which others may keep */
    @PostMapping("/{id}/sign-out-device")
    fun signOut(@PathVariable id: String, @RequestParam session: String, @AuthenticationPrincipal me: Administrator): ResponseEntity<Unit> {
        administration.signOut(me, id, session)
        return Said.DEVICE_SIGNED_OUT.at(To.user(id))
    }

    @PostMapping("/{id}/sign-out")
    fun signOutEverywhere(@PathVariable id: String, @AuthenticationPrincipal me: Administrator): ResponseEntity<Unit> {
        administration.signOutEverywhere(me, id)
        return Said.SIGNED_OUT.at(To.user(id))
    }

    @GetMapping("/{id}/delete")
    fun askToDelete(@PathVariable id: String, @AuthenticationPrincipal me: Administrator, model: Model): String {
        about(id, me, model)
        // Who decides whether they can come back, see Providers.userOf.
        model.addAttribute("groupDecides", settings.providers.values.any { membership.decides(it.issuer) })
        model.addAttribute("signUp", settings.signUp)
        return "backoffice/user-delete"
    }

    @PostMapping("/{id}/delete")
    fun delete(@PathVariable id: String, @RequestParam name: String?, @AuthenticationPrincipal me: Administrator, model: Model, response: HttpServletResponse): Any {
        val user = users.byId(id) ?: throw Users.noUser()
        if (name == null || Users.key(name) != Users.key(user.username)) {
            response.status = HttpStatus.BAD_REQUEST.value()
            model.addAttribute("wrong", true)
            return askToDelete(id, me, model)
        }
        administration.delete(me, id)
        return Said.DELETED.at(To.USERS)
    }

    private fun about(id: String, me: Administrator, model: Model): User {
        val user = users.byId(id) ?: throw Users.noUser()
        model.addAttribute("person", people.one(id) ?: throw Users.noUser())
        model.addAttribute("portfolio", people.portfolio(id))
        val themselves = administration.isThemselves(me, user)
        model.addAttribute("themselves", themselves)
        model.addAttribute("why", if (themselves) "This is you, and nobody can turn off or delete themselves" else users.whyNeeded(user))
        model.addAttribute("now", clock.millis())
        return user
    }
}
