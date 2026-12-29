package dk.frankbille.kortopia.server.imagedelivery

import dk.frankbille.kortopia.server.delivery.DeliveryTally

/** The pictures of a delivery, ready to be saved. */
class PreparedImages(
    val images: List<PreparedImage>,
    /** By the id of the card. */
    val thumbnails: Map<String, Thumbnail>,
    /** Has what was refused already. */
    val tally: DeliveryTally,
)
