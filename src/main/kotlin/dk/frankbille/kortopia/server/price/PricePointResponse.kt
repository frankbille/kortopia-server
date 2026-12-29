package dk.frankbille.kortopia.server.price

import java.time.LocalDate

data class PricePointResponse(
    val day: String,
    val market: Int?,
    val low: Int?,
) {

    constructor(price: HistoricPrice) : this(
        day = LocalDate.ofEpochDay(price.day.toLong()).toString(),
        market = price.market,
        low = price.low,
    )
}
