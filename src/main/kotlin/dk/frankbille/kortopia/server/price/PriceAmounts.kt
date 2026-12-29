package dk.frankbille.kortopia.server.price

/** In hundredths. Either can be missing. */
data class PriceAmounts(
    val market: Int?,
    val low: Int?,
)
