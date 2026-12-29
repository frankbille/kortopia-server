package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.useradministration.ChangeUserInput
import dk.frankbille.kortopia.server.useradministration.UserAdministrationService
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.session.MembershipService
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.user.IdentityService
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.web.safeText
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.time.Clock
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

data class Device(val session: String, val name: String, val signedInAt: Long, val usedAt: Long)

/** Users, and what can be done with them. What must not be done is said in [UserAdministrationService], and nothing is changed here without it. */
@Controller
@RequestMapping("$BACKOFFICE/users")
class UserPages(
    private val people: People, private val identities: IdentityService, private val users: UserService, private val sessions: SessionService, private val administration: UserAdministrationService, private val membership: MembershipService,
    private val settings: KortopiaProperties, private val clock: Clock,
) {
    @GetMapping
    fun list(@RequestParam done: String?, request: HttpServletRequest, model: Model): String {
        val paging = Paging.of(request, people.count())
        model.addAttribute("people", people.list(paging.toPageable()))
        model.addAttribute("paging", paging)
        model.addAttribute("outsiders", people.outsiders())
        model.addAttribute("now", clock.millis())
        model.addAttribute("done", Notice.findText(done))
        return "backoffice/users"
    }

    @GetMapping("/{id}")
    fun one(@PathVariable id: String, @RequestParam done: String?, @AuthenticationPrincipal me: BackofficeAdministrator, model: Model): String {
        val user = about(id, me, model)
        val providers = identities.findIdentities(id).map { it.provider }.distinct().map { settings.providers[it]?.name?.ifBlank { null } ?: it }
        model.addAttribute("ways", (listOfNotNull("a password".takeIf { user.hasPassword }) + providers).joinToString(" or ").ifEmpty { "nothing yet" }.replaceFirstChar(Char::uppercase))
        model.addAttribute("createdAt", user.createdAt)
        model.addAttribute("devices", sessions.findUsableSessions(id).map { Device(it.id, safeText(it.device, 100), it.signedInAt, it.lastUsedAt) })
        model.addAttribute("done", Notice.findText(done))
        return "backoffice/user"
    }

    @PostMapping("/{id}/turn-off")
    fun turnOff(@PathVariable id: String, @AuthenticationPrincipal me: BackofficeAdministrator): ResponseEntity<Unit> {
        administration.changeUser(me, id, ChangeUserInput(disabled = true))
        return Notice.TURNED_OFF.redirectTo(To.user(id))
    }

    @PostMapping("/{id}/turn-on")
    fun turnOn(@PathVariable id: String, @AuthenticationPrincipal me: BackofficeAdministrator): ResponseEntity<Unit> {
        administration.changeUser(me, id, ChangeUserInput(disabled = false))
        return Notice.TURNED_ON.redirectTo(To.user(id))
    }

    /** @param session in the form and not in the address, which others may keep */
    @PostMapping("/{id}/sign-out-device")
    fun signOut(@PathVariable id: String, @RequestParam session: String, @AuthenticationPrincipal me: BackofficeAdministrator): ResponseEntity<Unit> {
        administration.signOut(me, id, session)
        return Notice.DEVICE_SIGNED_OUT.redirectTo(To.user(id))
    }

    @PostMapping("/{id}/sign-out")
    fun signOutEverywhere(@PathVariable id: String, @AuthenticationPrincipal me: BackofficeAdministrator): ResponseEntity<Unit> {
        administration.signOutEverywhere(me, id)
        return Notice.SIGNED_OUT.redirectTo(To.user(id))
    }

    @GetMapping("/{id}/delete")
    fun askToDelete(@PathVariable id: String, @AuthenticationPrincipal me: BackofficeAdministrator, model: Model): String {
        about(id, me, model)
        // Who decides whether they can come back, see ProviderUserService.
        model.addAttribute("groupDecides", settings.providers.values.any { membership.isDecidedBy(it.issuer) })
        model.addAttribute("signUp", settings.signUp)
        return "backoffice/user-delete"
    }

    @PostMapping("/{id}/delete")
    fun delete(@PathVariable id: String, @RequestParam name: String?, @AuthenticationPrincipal me: BackofficeAdministrator, model: Model, response: HttpServletResponse): Any {
        val user = users.getUser(id)
        if (name == null || User.keyOf(name) != User.keyOf(user.username)) {
            response.status = HttpStatus.BAD_REQUEST.value()
            model.addAttribute("wrong", true)
            return askToDelete(id, me, model)
        }
        administration.deleteUser(me, id)
        return Notice.DELETED.redirectTo(To.USERS)
    }

    private fun about(id: String, me: BackofficeAdministrator, model: Model): User {
        val user = users.getUser(id)
        model.addAttribute("person", people.one(user))
        model.addAttribute("portfolio", people.portfolio(id))
        val themselves = administration.isOwnUser(me, user)
        model.addAttribute("themselves", themselves)
        model.addAttribute("why", if (themselves) "This is you, and nobody can turn off or delete themselves" else users.findReasonToKeep(user))
        model.addAttribute("now", clock.millis())
        return user
    }
}
