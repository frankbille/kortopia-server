package dk.frankbille.kortopia.server.portfolio.sync

import dk.frankbille.kortopia.server.portfolio.copy.SavedCard

class SyncedCopy(
    val id: String,
    val card: SavedCard,
    val version: String,
    val condition: String,
    val addedAt: Long,
)
