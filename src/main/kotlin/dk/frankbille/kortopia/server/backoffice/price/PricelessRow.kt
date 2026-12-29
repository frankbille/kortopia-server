package dk.frankbille.kortopia.server.backoffice.price

/** Cards without a price in one language, counted as on the pages about what is missing. */
data class PricelessRow(
    val language: String,
    val cards: Long,
    val lost: Long,
    val never: Long,
    val standsOut: Long,
)
