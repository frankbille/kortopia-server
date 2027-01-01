package dk.frankbille.kortopia.server.price.graded.delivery

import dk.frankbille.kortopia.server.delivery.DeliveredContent
import dk.frankbille.kortopia.server.delivery.DeliveryResponse
import dk.frankbille.kortopia.server.synckey.Deliverer
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/ingest")
class GradedPriceDeliveryController(
    private val gradedPriceDeliveryService: GradedPriceDeliveryService,
) {

    @PostMapping("/graded-prices")
    fun deliverGradedPrices(
        @RequestParam source: String,
        @RequestParam currency: String,
        @RequestParam day: String,
        @RequestParam(defaultValue = "false") strict: Boolean,
        @AuthenticationPrincipal deliverer: Deliverer,
        request: HttpServletRequest,
    ): ResponseEntity<DeliveryResponse> =
        DeliveryResponse.answer(
            gradedPriceDeliveryService.deliverPrices(
                deliverer = deliverer,
                content = DeliveredContent(request),
                source = source,
                currency = currency,
                day = day,
                isStrict = strict,
            ),
        )
}
