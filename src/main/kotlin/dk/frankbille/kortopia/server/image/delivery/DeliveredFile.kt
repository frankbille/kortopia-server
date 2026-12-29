package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.card.isCatalogId
import dk.frankbille.kortopia.server.image.CardImageId
import dk.frankbille.kortopia.server.image.ImageSize
import jakarta.servlet.http.Part

/** A file in a delivery. Its [name] says what it is a picture of, such as `large:en/moss-001`. */
class DeliveredFile(
    val name: String,
    val bytes: Long,
    val read: () -> ByteArray,
) {

    constructor(part: Part) : this(
        name = part.name,
        bytes = part.size,
        read = { part.inputStream.use { it.readAllBytes() } },
    )

    /** Null when the name is wrong. */
    val imageId: CardImageId? = findImageId()

    private fun findImageId(): CardImageId? {
        val size = ImageSize.find(name.substringBefore(':'))
        val cardId = name.substringAfter(':', "")
        return if (size != null && isCatalogId(cardId)) CardImageId(cardId, size.id) else null
    }
}
