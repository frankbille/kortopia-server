package dk.frankbille.kortopia.server.portfolio.copy

/** What can be changed about a copy. */
data class CopyState(
    val version: String,
    val condition: String,
    val removedAt: Long?,
)
