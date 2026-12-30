package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.portfolio.copy.CardCondition
import dk.frankbille.kortopia.server.portfolio.copy.SavedCard
import dk.frankbille.kortopia.server.portfolio.grading.Grading

class SyncedCopy(
    val id: String,
    val card: SavedCard,
    val version: String,
    val condition: CardCondition?,
    val grading: Grading?,
    val addedAt: Long,
)
