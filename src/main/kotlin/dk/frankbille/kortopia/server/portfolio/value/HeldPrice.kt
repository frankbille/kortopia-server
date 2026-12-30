package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.portfolio.copy.CardCondition

/** How many copies the user has now with this latest price, condition and grading company. */
class HeldPrice(
    val source: String,
    val currency: String,
    val market: Int?,
    val low: Int?,
    val condition: CardCondition?,
    val gradingCompany: String?,
    val copies: Long,
)
