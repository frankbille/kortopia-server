package dk.frankbille.kortopia.server.portfolio.value

/** What a portfolio is worth with the latest prices of one source. [priced] copies have a price there. */
data class ValueNow(
    val source: String,
    val currency: String,
    val value: Long,
    val priced: Long,
)
