package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.price.graded.GradedPriceSeries
import java.time.LocalDate

/** `GradedPrice` in the contract. */
data class GradedPriceResponse(
    val card: String,
    val version: String,
    val company: String,
    val grade: String,
    val source: String,
    val currency: String,
    val day: String,
    val market: Int?,
    val low: Int?,
) {

    constructor(series: GradedPriceSeries) : this(
        card = series.cardId,
        version = series.version,
        company = series.company,
        grade = series.grade,
        source = series.source,
        currency = series.currency,
        day = LocalDate.ofEpochDay(series.day.toLong()).toString(),
        market = series.market,
        low = series.low,
    )
}
