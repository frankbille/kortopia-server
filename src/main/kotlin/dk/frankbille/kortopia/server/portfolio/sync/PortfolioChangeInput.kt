package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.portfolio.copy.SavedCardInput
import dk.frankbille.kortopia.server.portfolio.grading.GradingInput

/**
 * Every field may be missing here, although the contract says otherwise: one bad change in a queue must be refused by
 * itself, not make the whole request fail again and again.
 */
data class PortfolioChangeInput(
    val id: String?,
    val type: String?,
    val copy: String?,
    val card: SavedCardInput?,
    val version: String?,
    val condition: String?,
    val grading: GradingInput?,
    val at: Long?,
)
