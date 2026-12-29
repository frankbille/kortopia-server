package dk.frankbille.kortopia.server.image

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
class ImageController(
    private val imageSender: ImageSender,
    properties: KortopiaProperties,
) {

    private val cacheScope = if (properties.publicCatalog) "public" else "private"

    @GetMapping("/api/v1/images/{language}/{card}/{size}")
    fun getImage(
        @PathVariable language: String,
        @PathVariable card: String,
        @PathVariable size: String,
        @RequestParam("v") version: String?,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) = imageSender.send(
        language = language,
        card = card,
        size = size,
        version = version,
        cacheScope = cacheScope,
        isRemovedToo = false,
        request = request,
        response = response,
    )
}
