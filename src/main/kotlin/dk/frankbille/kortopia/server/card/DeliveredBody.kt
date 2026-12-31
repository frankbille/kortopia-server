package dk.frankbille.kortopia.server.card

/** The body of a card as it was delivered, and whether the card is removed. */
data class DeliveredBody(
    val body: String,
    val isRemoved: Boolean,
)
