package dk.frankbille.kortopia.server.price

import java.time.LocalDate

data class PriceResponse(
    val card: String,
    val version: String,
    val source: String,
    val currency: String,
    val day: String,
    val market: Int?,
    val low: Int?,
) {

    constructor(series: PriceSeries) : this(
        card = series.cardId,
        version = series.version,
        source = series.source,
        currency = series.currency,
        day = LocalDate.ofEpochDay(series.day.toLong()).toString(),
        market = series.market,
        low = series.low,
    )
}
