package dk.frankbille.kortopia.server.backoffice.delivery

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.backoffice.QueryParameter
import jakarta.servlet.http.HttpServletRequest
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView

@Controller
@RequestMapping(PageAddresses.DELIVERIES)
class DeliveryPageController(
    private val deliveryPageService: DeliveryPageService,
) {

    @GetMapping
    fun showDeliveries(
        @RequestParam show: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val isOnlyWithTrouble = show == "trouble"
        val all = deliveryPageService.countDeliveries()
        val withTrouble = deliveryPageService.countDeliveriesWithTrouble()
        val paging = Paging.of(request, if (isOnlyWithTrouble) withTrouble else all)
        val troubleAddress = PageAddresses.page(PageAddresses.DELIVERIES, QueryParameter("show", "trouble"))
        val page =
            DeliveriesPage(
                choices =
                    listOf(
                        Choice("All", PageAddresses.DELIVERIES, !isOnlyWithTrouble, all),
                        Choice("With something refused or not saved", troubleAddress, isOnlyWithTrouble, withTrouble),
                    ),
                deliveries = deliveryPageService.findDeliveries(isOnlyWithTrouble, paging.toPageable()),
                paging = paging,
            )
        return ModelAndView("backoffice/deliveries", "page", page)
    }

    @GetMapping("/{id}")
    fun showDelivery(
        @PathVariable("id") deliveryId: String,
    ): ModelAndView {
        val page =
            DeliveryPage(
                delivery = deliveryPageService.getDelivery(deliveryId),
                lines = deliveryPageService.findRefusedLines(deliveryId),
            )
        return ModelAndView("backoffice/delivery", "page", page)
    }
}
