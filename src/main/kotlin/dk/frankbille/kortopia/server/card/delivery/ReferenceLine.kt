package dk.frankbille.kortopia.server.card.delivery

/** What a source calls the card. */
data class ReferenceLine(
    val source: String? = null,
    val id: String? = null,
    val version: String? = null,
)
