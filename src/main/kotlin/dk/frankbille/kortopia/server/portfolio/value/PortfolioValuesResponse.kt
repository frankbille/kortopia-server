package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.web.StoredJson

data class PortfolioValuesResponse(
    val cursor: String,
    val more: Boolean,
    val days: List<PortfolioDayResponse>,
) {

    constructor(changes: PortfolioValueChanges) : this(
        cursor = changes.cursor,
        more = changes.isMore,
        days = changes.days.map { PortfolioDayResponse(it.toValueDay(), it.graded?.let(::StoredJson)) },
    )
}
