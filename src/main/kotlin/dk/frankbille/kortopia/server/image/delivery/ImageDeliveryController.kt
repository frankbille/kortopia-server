package dk.frankbille.kortopia.server.image.delivery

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
@RequestMapping("/api/v1/ingest/images")
class ImageDeliveryController(
    private val imageDeliveryService: ImageDeliveryService,
    private val objectMapper: ObjectMapper,
) {

    @PostMapping
    fun deliverImages(
        @RequestParam(defaultValue = "false") strict: Boolean,
        @AuthenticationPrincipal deliverer: Deliverer,
        request: HttpServletRequest,
    ): ResponseEntity<DeliveryResponse> =
        DeliveryResponse.answer(
            imageDeliveryService.deliverImages(
                deliverer = deliverer,
                contentType = request.contentType,
                readFiles = { request.parts.map(::DeliveredFile) },
                isStrict = strict,
            ),
        )

    @GetMapping
    fun getImages(response: HttpServletResponse) =
        response.writeLines(imageDeliveryService.readImages().map(objectMapper::writeValueAsString))
}
