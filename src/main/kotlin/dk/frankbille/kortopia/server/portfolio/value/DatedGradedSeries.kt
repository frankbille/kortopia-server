package dk.frankbille.kortopia.server.portfolio.value

/** A series of graded prices, with the first day it has a point for. */
class DatedGradedSeries(
    val id: Int,
    val cardId: String,
    val version: String,
    val company: String,
    val grade: String,
    val source: String,
    val currency: String,
    val firstDay: Int?,
) {

    val key get() = GradedKey(cardId, version, company, grade)
}
