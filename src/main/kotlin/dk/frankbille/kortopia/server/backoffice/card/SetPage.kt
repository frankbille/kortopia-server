package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.CardCounts
import dk.frankbille.kortopia.server.backoffice.CardRow
import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.backoffice.SetInfo

/** A set and its cards. */
data class SetPage(
    val isPreparing: Boolean,
    val set: SetInfo,
    val counts: CardCounts,
    val missingNumbers: List<String>,
    val choices: List<Choice>,
    val paging: Paging,
    val cards: List<CardRow>,
)
