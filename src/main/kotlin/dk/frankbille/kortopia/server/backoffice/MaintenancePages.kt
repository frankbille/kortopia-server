package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.administration.AdministrationService
import dk.frankbille.kortopia.server.administration.AdministratorAction
import dk.frankbille.kortopia.server.administration.AdministratorActionType
import dk.frankbille.kortopia.server.maintenance.MaintenanceService
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.session.BACKOFFICE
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
class MaintenancePages(private val maintenanceService: MaintenanceService, private val administrationService: AdministrationService) {
    data class Line(val action: AdministratorAction, val what: String)

    @GetMapping
    fun all(@RequestParam done: String?, request: HttpServletRequest, model: Model): String {
        val paging = Paging.of(request, administrationService.countActions())
        model.addAttribute("lines", administrationService.findActions(paging.toPageable()).map { Line(it, text(it.type)) })
        model.addAttribute("paging", paging)
        model.addAttribute("done", Notice.findText(done))
        return "backoffice/maintenance"
    }

    @GetMapping("/fetch-again")
    fun askToFetchAgain() = "backoffice/fetch-again"

    @PostMapping("/fetch-again")
    fun fetchAgain(@AuthenticationPrincipal me: BackofficeAdministrator): ResponseEntity<Unit> {
        maintenanceService.expireCursors(me)
        return Notice.FETCH_AGAIN.redirectTo(To.MAINTENANCE)
    }

    private fun text(deed: AdministratorActionType?): String = when (deed) {
        AdministratorActionType.USER_MADE -> "Made the user"
        AdministratorActionType.USER_TURNED_OFF -> "Turned off the user"
        AdministratorActionType.USER_TURNED_ON -> "Turned on the user"
        AdministratorActionType.USER_DELETED -> "Deleted the user, with their portfolio"
        AdministratorActionType.USER_SIGNED_OUT -> "Signed out the user everywhere"
        AdministratorActionType.DEVICE_SIGNED_OUT -> "Signed out the user on one device"
        AdministratorActionType.PASSWORD_SET -> "Gave the user a new password"
        AdministratorActionType.EMAIL_SET -> "Changed the email of the user"
        AdministratorActionType.MADE_ADMINISTRATOR -> "Made the user an administrator"
        AdministratorActionType.NO_LONGER_ADMINISTRATOR -> "Made the user no longer an administrator"
        AdministratorActionType.PROVIDERS_FORGOTTEN -> "Forgot who the user is at the providers"
        AdministratorActionType.KEY_MADE -> "Made the sync key"
        AdministratorActionType.KEY_WITHDRAWN -> "Withdrew the sync key"
        AdministratorActionType.FETCH_AGAIN -> "Made all apps fetch everything again"
        null -> "Something this version doesn't know"
    }
}
