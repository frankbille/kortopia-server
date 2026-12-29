package dk.frankbille.kortopia.server.portfolio.copy

/** A copy that isn't in the database yet. */
class NewCopy(
    val id: String,
    val card: SavedCard,
    val state: CopyState,
    val addedAt: Long,
)
