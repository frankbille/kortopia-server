package dk.frankbille.kortopia.server.pricestatistics

/** The part of a [PriceDayTotal] that the day after is compared with. */
data class PriceDaySum(
    val id: PriceDayTotalId,
    val prices: Int,
    val value: Long,
) {

    constructor(total: PriceDayTotal) : this(total.id, total.prices, total.value)
}
