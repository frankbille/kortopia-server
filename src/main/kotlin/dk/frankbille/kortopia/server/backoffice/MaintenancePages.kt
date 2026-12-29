package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.users.Administration
import dk.frankbille.kortopia.server.users.Administrator
import dk.frankbille.kortopia.server.users.BACKOFFICE
import dk.frankbille.kortopia.server.users.Deed
import dk.frankbille.kortopia.server.users.Done
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam

/** What is needed now and then, and the list of what administrators did. */
@Controller
@RequestMapping("$BACKOFFICE/maintenance")
class MaintenancePages(private val administration: Administration) {
    data class Line(val done: Done, val what: String)

    @GetMapping
    fun all(@RequestParam done: String?, request: HttpServletRequest, model: Model): String {
        val paging = Paging.of(request, administration.count())
        model.addAttribute("lines", administration.done(paging.size, paging.offset).map { Line(it, text(it.what)) })
        model.addAttribute("paging", paging)
        model.addAttribute("done", Said.of(done))
        return "backoffice/maintenance"
    }

    @GetMapping("/fetch-again")
    fun askToFetchAgain() = "backoffice/fetch-again"

    @PostMapping("/fetch-again")
    fun fetchAgain(@AuthenticationPrincipal me: Administrator): ResponseEntity<Unit> {
        administration.fetchAgain(me)
        return Said.FETCH_AGAIN.at(To.MAINTENANCE)
    }

    private fun text(deed: Deed?): String = when (deed) {
        Deed.USER_MADE -> "Made the user"
        Deed.USER_TURNED_OFF -> "Turned off the user"
        Deed.USER_TURNED_ON -> "Turned on the user"
        Deed.USER_DELETED -> "Deleted the user, with their portfolio"
        Deed.USER_SIGNED_OUT -> "Signed out the user everywhere"
        Deed.DEVICE_SIGNED_OUT -> "Signed out the user on one device"
        Deed.PASSWORD_SET -> "Gave the user a new password"
        Deed.EMAIL_SET -> "Changed the email of the user"
        Deed.MADE_ADMINISTRATOR -> "Made the user an administrator"
        Deed.NO_LONGER_ADMINISTRATOR -> "Made the user no longer an administrator"
        Deed.PROVIDERS_FORGOTTEN -> "Forgot who the user is at the providers"
        Deed.KEY_MADE -> "Made the sync key"
        Deed.KEY_WITHDRAWN -> "Withdrew the sync key"
        Deed.FETCH_AGAIN -> "Made all apps fetch everything again"
        null -> "Something this version doesn't know"
    }
}
