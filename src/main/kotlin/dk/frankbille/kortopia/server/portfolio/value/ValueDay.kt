package dk.frankbille.kortopia.server.portfolio.value

/**
 * A day of a portfolio, with the prices of one source. `PortfolioDay` in the contract says what the numbers are. Two are
 * equal when all of them are, so that only days that became another are written.
 */
data class ValueDay(
    val source: String,
    val currency: String,
    /** Counted from 1970. */
    val day: Int,
    val value: Long,
    val copies: Int,
    val unpriced: Int,
    val olderPrice: Int,
    val fromPrices: Long?,
    val fromCards: Long?,
)
