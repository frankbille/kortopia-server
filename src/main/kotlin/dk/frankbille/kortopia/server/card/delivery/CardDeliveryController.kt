package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.delivery.DeliveredContent
import dk.frankbille.kortopia.server.delivery.DeliveryResponse
import dk.frankbille.kortopia.server.synckey.Deliverer
import dk.frankbille.kortopia.server.web.writeLines
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/ingest")
class CardDeliveryController(
    private val cardDeliveryService: CardDeliveryService,
) {

    @PostMapping("/sets")
    fun deliverSets(
        @RequestParam(defaultValue = "false") strict: Boolean,
        @RequestParam(defaultValue = "100") allowRemovals: Int,
        @AuthenticationPrincipal deliverer: Deliverer,
        request: HttpServletRequest,
    ): ResponseEntity<DeliveryResponse> =
        DeliveryResponse.answer(
            cardDeliveryService.deliverSets(deliverer, DeliveredContent(request), strict, allowRemovals),
        )

    @PostMapping("/cards")
    fun deliverCards(
        @RequestParam(defaultValue = "false") strict: Boolean,
        @RequestParam(defaultValue = "100") allowRemovals: Int,
        @AuthenticationPrincipal deliverer: Deliverer,
        request: HttpServletRequest,
    ): ResponseEntity<DeliveryResponse> =
        DeliveryResponse.answer(
            cardDeliveryService.deliverCards(deliverer, DeliveredContent(request), strict, allowRemovals),
        )

    @GetMapping("/sets")
    fun getDeliveredSets(response: HttpServletResponse) = response.writeLines(cardDeliveryService.readSets())

    @GetMapping("/cards")
    fun getDeliveredCards(response: HttpServletResponse) = response.writeLines(cardDeliveryService.readCards())
}
