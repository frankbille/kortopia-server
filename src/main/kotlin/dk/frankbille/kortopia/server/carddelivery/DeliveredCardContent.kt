package dk.frankbille.kortopia.server.carddelivery

/** All that can be another when a card is delivered again. It is compared as finished text. */
data class DeliveredCardContent(
    val setId: String,
    val position: Int,
    val body: String,
    val details: String,
)
