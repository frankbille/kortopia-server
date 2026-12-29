package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.CardRow
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.backoffice.SetCounts

/** The sets and cards that were found. */
data class SearchPage(
    val isPreparing: Boolean,
    val languages: List<String>,
    val typed: String,
    val language: String?,
    val sets: List<SetCounts>,
    val moreSets: Int,
    val paging: Paging,
    val cards: List<CardRow>,
)
