package dk.frankbille.kortopia.server.web

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component

private val JSON_WITH_CHARSET = MediaType(MediaType.APPLICATION_JSON, Charsets.UTF_8)

/** The answers with what everybody gets alike: cards, prices, pictures and rates. */
@Component
class CatalogResponses(
    properties: KortopiaProperties,
) {

    /** Kept by the phone, which asks each time whether it is still right. */
    private val cacheControl = if (properties.publicCatalog) "public, no-cache" else "private, no-cache"

    fun <T : Any> json(body: T): ResponseEntity<T> =
        ResponseEntity
            .ok()
            .contentType(JSON_WITH_CHARSET)
            .body(body)

    /** Answers with 304 when the caller has it already, and then [makeBody] isn't called. */
    fun <T : Any> jsonUnlessKnown(
        request: HttpServletRequest,
        entityTag: String,
        makeBody: () -> T,
    ): ResponseEntity<T> {
        val isKnown = isKnown(request, entityTag)
        val response =
            ResponseEntity
                .status(if (isKnown) HttpStatus.NOT_MODIFIED else HttpStatus.OK)
                .header(HttpHeaders.ETAG, entityTag)
                .header(HttpHeaders.CACHE_CONTROL, cacheControl)
        return if (isKnown) {
            response.build()
        } else {
            response
                .contentType(JSON_WITH_CHARSET)
                .body(makeBody())
        }
    }

    private fun isKnown(
        request: HttpServletRequest,
        entityTag: String,
    ): Boolean =
        request
            .getHeaders(HttpHeaders.IF_NONE_MATCH)
            .asSequence()
            .flatMap { it.split(',') }
            .map { it.trim() }
            .any { it == "*" || it.removePrefix("W/") == entityTag.removePrefix("W/") }
}
