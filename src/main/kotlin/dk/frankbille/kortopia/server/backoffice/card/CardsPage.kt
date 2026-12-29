package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.CardCounts
import dk.frankbille.kortopia.server.backoffice.CardGroup
import dk.frankbille.kortopia.server.backoffice.Sorting

/** All languages. */
data class CardsPage(
    val isPreparing: Boolean,
    val languages: List<String>,
    val sorting: Sorting,
    val groups: List<CardGroup>,
    val total: CardCounts,
)
