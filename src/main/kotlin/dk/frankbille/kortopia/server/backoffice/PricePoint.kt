package dk.frankbille.kortopia.server.backoffice

/** What a card cost on a day, counted from 1970. */
data class PricePoint(
    val day: Long,
    val market: Long?,
    val low: Long?,
)
