package dk.frankbille.kortopia.server.portfolio.copy

/** A copy as it is in the database, with the card as text. */
class StoredCopy(
    val id: String,
    val card: String,
    val version: String,
    val condition: CardCondition?,
    val addedAt: Long,
    val removedAt: Long?,
    val revision: Long,
)
