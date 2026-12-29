package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.price.PriceAmounts

/** The price of a series on the day that is delivered. */
data class StoredPoint(
    val seriesId: Int,
    val amounts: PriceAmounts,
) {

    constructor(seriesId: Int, market: Int?, low: Int?) : this(seriesId, PriceAmounts(market, low))
}
