package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import jakarta.servlet.http.HttpServletRequest
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView

@Controller
@RequestMapping(PageAddresses.SCANS)
class ScanPageController(
    private val scanPageService: ScanPageService,
) {

    @GetMapping
    fun showOverview(
        @RequestParam app: String?,
        @RequestParam by: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val page = scanPageService.describeOverview(app, by) { Paging.of(request, it) }
        return ModelAndView("backoffice/scans", "page", page)
    }

    @GetMapping("/mixed-up")
    fun showMixedUp(
        @RequestParam app: String?,
        @RequestParam pictures: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val page = scanPageService.describeMixedUp(app, pictures) { total, size -> Paging.of(request, total, size) }
        return ModelAndView("backoffice/scans-mixed-up", "page", page)
    }

    @GetMapping("/limits")
    fun showLimits(
        @RequestParam app: String?,
        @RequestParam rule: String?,
        @RequestParam measure: String?,
    ): ModelAndView =
        ModelAndView("backoffice/scans-limits", "page", scanPageService.describeLimits(app, rule, measure))

    @GetMapping("/versions")
    fun showVersions(
        @RequestParam newer: String?,
        @RequestParam older: String?,
    ): ModelAndView = ModelAndView("backoffice/scans-versions", "page", scanPageService.describeVersions(newer, older))
}
