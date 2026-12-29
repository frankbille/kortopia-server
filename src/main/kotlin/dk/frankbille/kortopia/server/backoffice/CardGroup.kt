package dk.frankbille.kortopia.server.backoffice

/**
 * A line in a table of languages, series or sets. [released] is as it was delivered, `2030-06-14`, and for several sets
 * that of the newest.
 */
data class CardGroup(
    val name: String,
    val address: String,
    val note: String?,
    val released: String?,
    val counts: CardCounts,
)
