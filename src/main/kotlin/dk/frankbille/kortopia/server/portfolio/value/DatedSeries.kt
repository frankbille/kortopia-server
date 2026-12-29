package dk.frankbille.kortopia.server.portfolio.value

/** A series, with the first day it has a price for. */
class DatedSeries(
    val id: Int,
    val cardId: String,
    val version: String,
    val source: String,
    val currency: String,
    val firstDay: Int?,
)
