package dk.frankbille.kortopia.server.portfolio.sync

/** What a phone is told. */
class PortfolioChanges(
    val cursor: String,
    val isMore: Boolean,
    val refused: List<RefusedChange>,
    val copies: List<SyncedCopy>,
    val removedIds: List<String>,
)
