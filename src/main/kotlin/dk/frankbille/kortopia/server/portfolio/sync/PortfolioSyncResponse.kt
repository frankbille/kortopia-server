package dk.frankbille.kortopia.server.portfolio.sync

data class PortfolioSyncResponse(
    val cursor: String,
    val more: Boolean,
    val refused: List<RefusedChangeResponse>,
    val copies: List<PortfolioCopyResponse>,
    val removed: List<String>,
) {

    constructor(changes: PortfolioChanges) : this(
        cursor = changes.cursor,
        more = changes.isMore,
        refused = changes.refused.map(::RefusedChangeResponse),
        copies = changes.copies.map(::PortfolioCopyResponse),
        removed = changes.removedIds,
    )
}
