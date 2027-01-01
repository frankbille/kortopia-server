package dk.frankbille.kortopia.server.portfolio.value

/** What the graded copies with prices from one source and currency are worth on a day. `GradedValue` in the contract. */
data class GradedPart(
    val source: String,
    val currency: String,
    val value: Long,
    val copies: Int,
    val fromPrices: Long?,
    val fromCards: Long?,
)
