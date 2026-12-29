package dk.frankbille.kortopia.server.portfolio.value

data class PortfolioValuesResponse(
    val cursor: String,
    val more: Boolean,
    val days: List<PortfolioDayResponse>,
) {

    constructor(changes: PortfolioValueChanges) : this(
        cursor = changes.cursor,
        more = changes.isMore,
        days = changes.days.map(::PortfolioDayResponse),
    )
}
