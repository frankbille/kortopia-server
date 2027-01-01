package dk.frankbille.kortopia.server.portfolio.graded

data class GradedPriceChangesResponse(
    val cursor: String,
    val more: Boolean,
    val prices: List<GradedPriceResponse>,
) {

    constructor(changes: GradedPriceChanges) : this(
        cursor = changes.cursor,
        more = changes.isMore,
        prices = changes.prices.map(::GradedPriceResponse),
    )
}
