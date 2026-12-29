package dk.frankbille.kortopia.server.portfolio.value

import java.time.LocalDate

data class PortfolioDayResponse(
    val day: String,
    val source: String,
    val currency: String,
    val value: Long,
    val copies: Int,
    val unpriced: Int,
    val olderPrice: Int,
    val fromPrices: Long?,
    val fromCards: Long?,
) {

    constructor(day: ValueDay) : this(
        day = LocalDate.ofEpochDay(day.day.toLong()).toString(),
        source = day.source,
        currency = day.currency,
        value = day.value,
        copies = day.copies,
        unpriced = day.unpriced,
        olderPrice = day.olderPrice,
        fromPrices = day.fromPrices,
        fromCards = day.fromCards,
    )
}
