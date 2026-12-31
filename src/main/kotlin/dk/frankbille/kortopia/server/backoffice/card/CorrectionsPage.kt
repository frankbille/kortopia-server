package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Paging

/** The list of all corrected cards. */
data class CorrectionsPage(
    val rows: List<CorrectedCardRow>,
    val paging: Paging,
    val choices: List<Choice>,
    val notice: String? = null,
)
