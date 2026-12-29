package dk.frankbille.kortopia.server.carddelivery

/** A card as it is in the database before a delivery. */
class StoredCard(
    val id: String,
    setId: String,
    position: Int,
    body: String,
    details: String,
    val isRemoved: Boolean,
) {

    val content = DeliveredCardContent(setId, position, body, details)
}
