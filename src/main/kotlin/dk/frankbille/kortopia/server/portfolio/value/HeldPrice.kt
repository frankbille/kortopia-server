package dk.frankbille.kortopia.server.portfolio.value

/** How many copies the user has now with this latest price and condition. */
class HeldPrice(
    val source: String,
    val currency: String,
    val market: Int?,
    val low: Int?,
    val condition: String,
    val copies: Long,
)
