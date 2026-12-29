package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.CardCounts
import dk.frankbille.kortopia.server.backoffice.CardGroup
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.backoffice.Sorting

/**
 * The sets of a language, or of one of its series. [groups] are the series, and are only there when no series was asked
 * for.
 */
data class LanguagePage(
    val isPreparing: Boolean,
    val language: String,
    val series: String?,
    val total: CardCounts,
    val sorting: Sorting,
    val groups: List<CardGroup>?,
    val sets: List<CardGroup>,
    val paging: Paging,
)
