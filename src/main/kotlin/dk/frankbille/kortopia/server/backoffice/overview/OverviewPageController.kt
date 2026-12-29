package dk.frankbille.kortopia.server.backoffice.overview

import dk.frankbille.kortopia.server.session.BACKOFFICE
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.servlet.ModelAndView

@Controller
class OverviewPageController(
    private val overviewPageService: OverviewPageService,
) {

    @GetMapping(BACKOFFICE, "$BACKOFFICE/")
    fun showOverview(): ModelAndView = ModelAndView("backoffice/overview", "page", overviewPageService.describeServer())
}
