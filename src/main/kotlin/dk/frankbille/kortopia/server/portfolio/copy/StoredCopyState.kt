package dk.frankbille.kortopia.server.portfolio.copy

class StoredCopyState(
    val id: String,
    val version: String,
    val condition: CardCondition?,
    val removedAt: Long?,
)
