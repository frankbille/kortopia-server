package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.Csv
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.servlet.ModelAndView
import java.time.Clock

/** The graded cards without a price. Its address is more exact than that of the other lists, so it wins over them. */
@Controller
@RequestMapping(PageAddresses.MISSING_GRADED)
class GradedMissingPageController(
    private val gradedMissingPageService: GradedMissingPageService,
    private val clock: Clock,
) {

    @GetMapping
    fun showList(request: HttpServletRequest): ModelAndView {
        val cards = gradedMissingPageService.findCards()
        val paging = Paging.of(request, cards.size.toLong())
        val shown = cards.drop(paging.offset.toInt()).take(paging.size)
        val page = GradedMissingPage(gradedMissingPageService.findRows(shown), paging)
        return ModelAndView("backoffice/missing-graded", "page", page)
    }

    @GetMapping("/csv")
    fun sendFile(response: HttpServletResponse) {
        val cards = gradedMissingPageService.findCards()
        Csv.send(response, "kortopia-missing-graded-${Format.shortDayOf(clock.millis())}") { csv ->
            csv.writeLine("Id", "Language", "Set id", "Set", "Number", "Name", "Version", "Grade")
            gradedMissingPageService.forEachRow(cards) {
                csv.writeLine(
                    it.card.id,
                    Format.language(it.card.language),
                    it.card.set,
                    it.card.setName,
                    it.card.number,
                    it.card.name,
                    it.version,
                    it.grade,
                )
            }
        }
    }
}
