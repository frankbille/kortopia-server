package dk.frankbille.kortopia.server.rate

data class ExchangeRateHistoryResponse(
    val base: String,
    val source: String,
    val days: List<ExchangeRateDayResponse>,
)
