package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.image.CardImageId
import dk.frankbille.kortopia.server.image.ImageDescription

/** A picture that was sent, and has been checked. */
class PreparedImage(
    val lineNumber: Int,
    val id: CardImageId,
    val description: ImageDescription,
    val read: () -> ByteArray,
)
