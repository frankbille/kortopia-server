package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Notice
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.backoffice.QueryParameter
import jakarta.servlet.http.HttpServletRequest
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView

/** The list of all corrected cards, where those the source has caught up with are easy to find. */
@Controller
class CorrectionsPageController(
    private val correctionsPageService: CorrectionsPageService,
) {

    @GetMapping(PageAddresses.CORRECTIONS)
    fun showCorrections(
        @RequestParam show: String?,
        @RequestParam done: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val onlyRedundant = show == "unneeded"
        val all = correctionsPageService.findAll()
        val shown = if (onlyRedundant) all.filter { it.isRedundant } else all
        val paging = Paging.of(request, shown.size.toLong())
        val redundant = all.count { it.isRedundant }.toLong()
        val page =
            CorrectionsPage(
                rows = shown.drop(paging.offset.toInt()).take(paging.size),
                paging = paging,
                choices =
                    listOf(
                        Choice(
                            title = "All corrected",
                            address = PageAddresses.page(PageAddresses.CORRECTIONS),
                            isHere = !onlyRedundant,
                            count = all.size.toLong(),
                        ),
                        Choice(
                            title = "No longer needed",
                            address =
                                PageAddresses.page(PageAddresses.CORRECTIONS, QueryParameter("show", "unneeded")),
                            isHere = onlyRedundant,
                            count = redundant,
                        ),
                    ),
                notice = Notice.findText(done),
            )
        return ModelAndView("backoffice/corrections", "page", page)
    }
}
