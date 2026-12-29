package dk.frankbille.kortopia.server.rate

import dk.frankbille.kortopia.server.web.StoredJson

/** One day of the history. */
data class ExchangeRateDayResponse(
    val day: String,
    val rates: StoredJson,
) {

    constructor(exchangeRates: ExchangeRates) : this(
        day = exchangeRates.date.toString(),
        rates = StoredJson(exchangeRates.rates),
    )

    /** The text the ETag of the history is made of. Another text would make every phone fetch it all again. */
    fun describeForEntityTag(): String = """{"day":"$day","rates":${rates.json}}"""
}
