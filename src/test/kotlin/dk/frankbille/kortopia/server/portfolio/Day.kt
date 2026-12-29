package dk.frankbille.kortopia.server.portfolio

/** A day as the tests compare them. The defaults are one priced copy and a day like the one before. */
data class Day(
    val value: Long,
    val copies: Int = 1,
    val unpriced: Int = 0,
    val older: Int = 0,
    val fromPrices: Long? = 0,
    val fromCards: Long? = 0,
)
