package dk.frankbille.kortopia.server.backoffice.card

/** The latest price from a source for one version, company and grade of a card. */
data class GradedPriceRow(
    val version: String,
    val grade: String,
    val source: String,
    val currency: String,
    val day: Long,
    val market: Long?,
    val low: Long?,
)
