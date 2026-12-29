package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.price.PriceAmounts

/** The latest price of a series, as in `price_series`. */
data class StoredPrice(
    val seriesId: Int,
    val key: PriceKey,
    val day: Int,
    val amounts: PriceAmounts,
    val revision: Long,
) {

    constructor(
        seriesId: Int,
        cardId: String,
        version: String,
        day: Int,
        market: Int?,
        low: Int?,
        revision: Long,
    ) : this(seriesId, PriceKey(cardId, version), day, PriceAmounts(market, low), revision)
}
