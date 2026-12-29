package dk.frankbille.kortopia.server.backoffice.maintenance

import dk.frankbille.kortopia.server.administration.AdministrationService
import dk.frankbille.kortopia.server.backoffice.Notice
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.maintenance.MaintenanceService
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView

/** What is needed now and then, and the list of what administrators did. */
@Controller
@RequestMapping("$BACKOFFICE/maintenance")
class MaintenancePageController(
    private val maintenanceService: MaintenanceService,
    private val administrationService: AdministrationService,
) {

    @GetMapping
    fun showMaintenance(
        @RequestParam done: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val paging = Paging.of(request, administrationService.countActions())
        val page =
            MaintenancePage(
                actions =
                    administrationService
                        .findActions(paging.toPageable())
                        .map(::AdministratorActionRow),
                paging = paging,
                notice = Notice.findText(done),
            )
        return ModelAndView("backoffice/maintenance", "page", page)
    }

    @GetMapping("/fetch-again")
    fun askToFetchAgain(): ModelAndView = ModelAndView("backoffice/fetch-again")

    @PostMapping("/fetch-again")
    fun fetchAgain(
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ResponseEntity<Unit> {
        maintenanceService.expireCursors(administrator)
        return Notice.FETCH_AGAIN.redirectTo(PageAddresses.MAINTENANCE)
    }
}
