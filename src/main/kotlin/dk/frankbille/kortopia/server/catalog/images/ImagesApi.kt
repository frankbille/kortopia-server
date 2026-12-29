package dk.frankbille.kortopia.server.catalog.images

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.catalog.NDJSON
import dk.frankbille.kortopia.server.catalog.alreadyHas
import dk.frankbille.kortopia.server.catalog.id
import dk.frankbille.kortopia.server.catalog.imageVersion
import dk.frankbille.kortopia.server.catalog.writeText
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.web.notFound
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.ObjectMapper

data class ImageLine(val card: String, val size: String, val sha256: String, val derived: Boolean)

/** Sends a picture to somebody who may see it: whoever calls this has made sure of that. */
@Component
internal class ImageSender(private val db: Database, private val store: ImageStore) {
    /** @param v the version in the address, and [scope] who may keep the answer: `public` or `private` */
    fun send(card: String, size: String, v: String?, scope: String, removedToo: Boolean, request: HttpServletRequest, response: HttpServletResponse) {
        val (sha256, contentType, bytes) = db.jdbc.query(
            "SELECT i.sha256, i.content_type, i.bytes FROM card_image i JOIN card c ON c.id = i.card_id WHERE i.card_id = ? AND i.size = ?" +
                if (removedToo) "" else " AND c.removed = FALSE",
            { rs, _ -> Triple(rs.getString(1), rs.getString(2), rs.getLong(3)) },
            card, size.takeIf { it == "small" || it == "large" }.orEmpty(),
        ).firstOrNull() ?: throw noPicture()
        // The address with the current version never gets another picture.
        val caching = if (v == imageVersion(sha256)) "$scope, max-age=31536000, immutable" else "$scope, no-cache"
        if (alreadyHas(request, response, "\"$sha256\"", caching)) return
        val file = store.open(sha256) ?: throw noPicture()
        file.use {
            response.contentType = contentType
            response.setContentLengthLong(bytes)
            it.transferTo(response.outputStream)
        }
    }

    private fun noPicture() = notFound("There is no such picture")
}

@RestController
internal class ImagesApi(private val db: Database, private val store: ImageStore, private val json: ObjectMapper, private val images: ImageSender, settings: KortopiaProperties) {
    private val scope = if (settings.publicCatalog) "public" else "private"

    @GetMapping("/api/v1/images/{language}/{card}/{size}")
    fun image(
        @PathVariable language: String,
        @PathVariable card: String,
        @PathVariable size: String,
        @RequestParam v: String?,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) {
        images.send(id(language, card, "picture"), size, v, scope, removedToo = false, request, response)
    }

    @GetMapping("/api/v1/ingest/images")
    fun list(response: HttpServletResponse) = response.writeText(NDJSON) { out ->
        var card = ""
        var size = ""
        do {
            val page = db.jdbc.query(
                "SELECT card_id, size, sha256, derived FROM card_image WHERE card_id >= ? AND (card_id > ? OR size > ?) " +
                    "ORDER BY card_id, size LIMIT 5000",
                { rs, _ -> ImageLine(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)) },
                card, card, size,
            )
            page.filter { store.exists(it.sha256) }.forEach { out.write(json.writeValueAsString(it)); out.write("\n") }
            val last = page.lastOrNull() ?: break
            card = last.card
            size = last.size
        } while (page.size == 5000)
    }
}
