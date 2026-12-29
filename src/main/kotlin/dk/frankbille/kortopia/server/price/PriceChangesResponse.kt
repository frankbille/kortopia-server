package dk.frankbille.kortopia.server.price

data class PriceChangesResponse(
    val cursor: String,
    val more: Boolean,
    val sources: List<PriceSourceResponse>,
    val prices: List<PriceResponse>,
) {

    constructor(changes: PriceChanges) : this(
        cursor = changes.cursor,
        more = changes.hasMore,
        sources = changes.sources.map(::PriceSourceResponse),
        prices = changes.prices.map(::PriceResponse),
    )
}
