package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import jakarta.servlet.http.HttpServletRequest
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView

@Controller
@RequestMapping(PageAddresses.PRICES)
class PricePageController(
    private val pricePageService: PricePageService,
) {

    @GetMapping
    fun showOverview(
        @RequestParam from: String?,
        @RequestParam language: String?,
        @RequestParam period: String?,
    ): ModelAndView =
        ModelAndView("backoffice/prices", "page", pricePageService.describeOverview(from, language, period))

    @GetMapping("/days")
    fun showDays(
        @RequestParam from: String?,
        @RequestParam language: String?,
        @RequestParam year: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val page =
            pricePageService.describeDays(from, language, year) { total, size ->
                Paging.of(request, total, size)
            }
        return ModelAndView("backoffice/price-days", "page", page)
    }

    @GetMapping("/changes")
    fun showChanges(
        @RequestParam from: String?,
        @RequestParam language: String?,
        @RequestParam since: String?,
        @RequestParam by: String?,
        @RequestParam least: String?,
    ): ModelAndView {
        val page = pricePageService.describeChanges(from, language, since, by, least)
        return ModelAndView("backoffice/price-changes", "page", page)
    }

    @GetMapping("/faults")
    fun showFaults(
        @RequestParam language: String?,
        @RequestParam period: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val page = pricePageService.describeFaults(language, period) { Paging.of(request, it) }
        return ModelAndView("backoffice/price-faults", "page", page)
    }
}
