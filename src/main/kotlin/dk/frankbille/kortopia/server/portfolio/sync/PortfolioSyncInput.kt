package dk.frankbille.kortopia.server.portfolio.sync

/** A change may be bad by itself: see [PortfolioChangeInput]. */
data class PortfolioSyncInput(
    val cursor: String?,
    val limit: Int?,
    val changes: List<PortfolioChangeInput?>,
)
