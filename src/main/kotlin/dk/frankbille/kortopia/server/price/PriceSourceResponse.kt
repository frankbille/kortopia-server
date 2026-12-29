package dk.frankbille.kortopia.server.price

import java.time.LocalDate

data class PriceSourceResponse(
    val source: String,
    val currency: String,
    val day: String,
) {

    constructor(priceSource: PriceSource) : this(
        source = priceSource.id.source,
        currency = priceSource.id.currency,
        day = LocalDate.ofEpochDay(priceSource.day.toLong()).toString(),
    )
}
