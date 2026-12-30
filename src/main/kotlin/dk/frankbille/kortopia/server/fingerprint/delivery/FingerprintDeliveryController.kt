package dk.frankbille.kortopia.server.fingerprint.delivery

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
import tools.jackson.databind.ObjectMapper

@RestController
@RequestMapping("/api/v1/ingest/fingerprints")
class FingerprintDeliveryController(
    private val fingerprintDeliveryService: FingerprintDeliveryService,
    private val objectMapper: ObjectMapper,
) {

    @PostMapping
    fun deliverFingerprints(
        @RequestParam method: String,
        @RequestParam(defaultValue = "false") strict: Boolean,
        @RequestParam(defaultValue = "100") allowRemovals: Int,
        @AuthenticationPrincipal deliverer: Deliverer,
        request: HttpServletRequest,
    ): ResponseEntity<DeliveryResponse> =
        DeliveryResponse.answer(
            fingerprintDeliveryService.deliverFingerprints(
                deliverer = deliverer,
                content = DeliveredContent(request),
                methodId = method,
                isStrict = strict,
                allowedRemovals = allowRemovals,
            ),
        )

    @GetMapping
    fun getFingerprints(
        @RequestParam method: String,
        response: HttpServletResponse,
    ) = response.writeLines(fingerprintDeliveryService.readFingerprints(method).map(objectMapper::writeValueAsString))
}
