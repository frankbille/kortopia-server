package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.portfolio.copy.CardCondition

/** @property conditionShares what a copy in each condition is worth, in percent of the usual price */
data class PortfolioSyncResponse(
    val cursor: String,
    val more: Boolean,
    val refused: List<RefusedChangeResponse>,
    val copies: List<PortfolioCopyResponse>,
    val removed: List<String>,
    val conditionShares: Map<String, Int>,
) {

    constructor(changes: PortfolioChanges) : this(
        cursor = changes.cursor,
        more = changes.isMore,
        refused = changes.refused.map(::RefusedChangeResponse),
        copies = changes.copies.map(::PortfolioCopyResponse),
        removed = changes.removedIds,
        conditionShares = CardCondition.entries.associate { it.code to it.share },
    )
}
