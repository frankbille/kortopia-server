package dk.frankbille.kortopia.server.portfolio.copy

import dk.frankbille.kortopia.server.portfolio.grading.Grading

class StoredCopyState(
    val id: String,
    val version: String,
    val condition: CardCondition?,
    val grading: Grading?,
    val removedAt: Long?,
)
