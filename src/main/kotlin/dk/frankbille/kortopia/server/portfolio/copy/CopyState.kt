package dk.frankbille.kortopia.server.portfolio.copy

/** What can be changed about a copy. */
data class CopyState(
    val version: String,
    val condition: CardCondition?,
    val removedAt: Long?,
) {

    val isMovedAway: Boolean
        get() = removedAt == MOVED_AWAY
}
