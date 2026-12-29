package dk.frankbille.kortopia.server.backoffice

/** The latest price of a series, as [CardRowRepository] reads it. */
data class StoredPriceNow(
    val cardId: String,
    val version: String,
    val source: String,
    val currency: String,
    val day: Int,
    val market: Int?,
    val low: Int?,
    val behind: Int,
)
