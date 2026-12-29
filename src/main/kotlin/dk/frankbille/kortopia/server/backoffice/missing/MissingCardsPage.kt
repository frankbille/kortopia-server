package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.CardRow

/** A list of cards. [lastPriced] is only there for the cards without a price. */
data class MissingCardsPage(
    val head: ListHead,
    val isRemovedList: Boolean,
    val cards: List<CardRow>,
    val lastPriced: Map<String, Long>?,
)
