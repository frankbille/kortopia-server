package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.web.StoredJson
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
    /** Left out unless the graded prices were asked for. */
    val graded: StoredJson?,
) {

    constructor(day: ValueDay, graded: StoredJson?) : this(
        day = LocalDate.ofEpochDay(day.day.toLong()).toString(),
        source = day.source,
        currency = day.currency,
        value = day.value,
        copies = day.copies,
        unpriced = day.unpriced,
        olderPrice = day.olderPrice,
        fromPrices = day.fromPrices,
        fromCards = day.fromCards,
        graded = graded,
    )
}
