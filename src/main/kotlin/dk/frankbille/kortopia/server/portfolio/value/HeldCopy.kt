package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.portfolio.copy.CardCondition

/** What of a copy has to do with its value on each day. */
class HeldCopy(
    val id: String,
    val cardId: String,
    val version: String,
    val condition: CardCondition?,
    val gradingCompany: String?,
    val gradingGrade: String?,
    val addedAt: Long,
    val removedAt: Long?,
)
