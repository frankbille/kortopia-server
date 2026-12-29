package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Paging

/** What is above every list. [selections] is only there where there is something to choose between. */
data class ListHead(
    val title: String,
    val explanation: String,
    val selections: List<Choice>?,
    val languages: List<Choice>,
    val nowhere: List<Choice>,
    val file: String,
    val paging: Paging,
)
