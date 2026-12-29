package dk.frankbille.kortopia.server.rate

import dk.frankbille.kortopia.server.web.StoredJson

/** All rates are what one euro is worth. They are the same for every day, so they aren't stored. */
const val BASE_CURRENCY = "EUR"

/** The European Central Bank. */
const val RATE_SOURCE = "ecb"

data class ExchangeRatesResponse(
    val day: String,
    val base: String,
    val source: String,
    val rates: StoredJson,
) {

    constructor(exchangeRates: ExchangeRates) : this(
        day = exchangeRates.date.toString(),
        base = BASE_CURRENCY,
        source = RATE_SOURCE,
        rates = StoredJson(exchangeRates.rates),
    )
}
