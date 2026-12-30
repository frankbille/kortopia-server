package dk.frankbille.kortopia.server.portfolio.copy

import dk.frankbille.kortopia.server.portfolio.grading.Grading

/** A copy as it is in the database, with the card as text. */
class StoredCopy(
    val id: String,
    val card: String,
    val version: String,
    val condition: CardCondition?,
    val grading: Grading?,
    val addedAt: Long,
    val removedAt: Long?,
    val revision: Long,
)
