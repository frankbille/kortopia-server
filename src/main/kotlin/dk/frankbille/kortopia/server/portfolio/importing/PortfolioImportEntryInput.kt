package dk.frankbille.kortopia.server.portfolio.importing

import dk.frankbille.kortopia.server.portfolio.copy.SavedCardInput

/**
 * Every field may be missing here, although the contract says otherwise: the answer says which entry is bad and why, as
 * it does for a change.
 */
data class PortfolioImportEntryInput(
    val id: String?,
    val card: SavedCardInput?,
    val version: String?,
    val quantity: Int?,
    val addedAt: Long?,
)
