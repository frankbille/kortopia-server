package dk.frankbille.kortopia.server.price

/** A price on a day, and what it is the price of. */
class HistoricPrice(
    val version: String,
    val source: String,
    val currency: String,
    val day: Int,
    val market: Int?,
    val low: Int?,
)
