package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.image.CardImage

/** A line in the list of pictures that the server has. */
data class DeliveredImageResponse(
    val card: String,
    val size: String,
    val sha256: String,
    val derived: Boolean,
) {

    constructor(image: CardImage) : this(
        card = image.id.cardId,
        size = image.id.size,
        sha256 = image.sha256,
        derived = image.isDerived,
    )
}
