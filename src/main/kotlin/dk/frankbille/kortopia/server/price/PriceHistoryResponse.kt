package dk.frankbille.kortopia.server.price

data class PriceHistoryResponse(
    val card: String,
    val series: List<PriceSeriesResponse>,
) {

    constructor(history: PriceHistory) : this(
        card = history.cardId,
        series =
            history.prices
                .groupBy { listOf(it.version, it.source, it.currency) }
                .values
                .map { prices ->
                    val first = prices.first()
                    PriceSeriesResponse(
                        version = first.version,
                        source = first.source,
                        currency = first.currency,
                        points = prices.map(::PricePointResponse),
                    )
                },
    )
}
