package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.portfolio.copy.SavedCard
import dk.frankbille.kortopia.server.portfolio.copy.toText

data class PortfolioCopyResponse(
    val id: String,
    val card: SavedCard,
    val version: String,
    val condition: String,
    val grading: GradingResponse?,
    val addedAt: Long,
) {

    constructor(copy: SyncedCopy) : this(
        id = copy.id,
        card = copy.card,
        version = copy.version,
        condition = copy.condition.toText(),
        grading = copy.grading?.let(::GradingResponse),
        addedAt = copy.addedAt,
    )
}
