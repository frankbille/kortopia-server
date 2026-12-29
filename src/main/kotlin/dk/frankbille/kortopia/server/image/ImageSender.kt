package dk.frankbille.kortopia.server.image

import dk.frankbille.kortopia.server.card.imageVersionOf
import dk.frankbille.kortopia.server.web.knows
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component

/** Sends a picture to somebody who may see it: whoever calls this has made sure of that. */
@Component
class ImageSender(
    private val imageService: ImageService,
    private val imageStore: ImageStore,
) {

    /**
     * @param version the one in the address
     * @param cacheScope who may keep the answer: `public` or `private`
     * @param isRemovedToo also the pictures of cards that are removed
     */
    fun send(
        language: String,
        card: String,
        size: String,
        version: String?,
        cacheScope: String,
        isRemovedToo: Boolean,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) {
        val image = imageService.findImage(language, card, size, isRemovedToo)
        val entityTag = "\"${image.sha256}\""
        // The address with the current version never gets another picture.
        val isForever = version == imageVersionOf(image.sha256)
        val cacheControl = if (isForever) "$cacheScope, max-age=31536000, immutable" else "$cacheScope, no-cache"
        response.setHeader(HttpHeaders.ETAG, entityTag)
        response.setHeader(HttpHeaders.CACHE_CONTROL, cacheControl)
        if (request.knows(entityTag)) {
            response.status = HttpServletResponse.SC_NOT_MODIFIED
            return
        }
        val file = imageStore.open(image.sha256) ?: throw ImageNotFoundException()
        file.use {
            response.contentType = image.contentType
            response.setContentLengthLong(image.bytes.toLong())
            it.transferTo(response.outputStream)
        }
    }
}
