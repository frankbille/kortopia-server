package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Choice

/** One card. */
data class CardPage(
    val details: CardDetails,
    val charts: List<CardChart>,
    val moreCharts: Int,
    val reaches: List<Choice>,
)
