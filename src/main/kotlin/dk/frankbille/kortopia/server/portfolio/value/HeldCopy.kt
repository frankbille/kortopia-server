package dk.frankbille.kortopia.server.portfolio.value

/** What of a copy has to do with its value on each day. */
class HeldCopy(
    val id: String,
    val cardId: String,
    val version: String,
    val condition: String,
    val addedAt: Long,
    val removedAt: Long?,
)
