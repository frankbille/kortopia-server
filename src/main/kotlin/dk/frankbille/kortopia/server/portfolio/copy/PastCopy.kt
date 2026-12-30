package dk.frankbille.kortopia.server.portfolio.copy

/** What a copy was until [untilAt], as in `portfolio_copy_past`. The number on its label isn't kept there. */
class PastCopy(
    val copyId: String,
    val untilAt: Long,
    val version: String,
    val condition: CardCondition?,
    val gradingCompany: String?,
    val gradingGrade: String?,
)
