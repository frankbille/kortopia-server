package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Paging

data class PriceFaultsPage(
    val left: Long,
    val reaches: List<Choice>,
    /** Null where there is only one. */
    val languages: List<Choice>?,
    val times: Int,
    val atLeast: String,
    val paging: Paging,
    val jumps: List<JumpRow>,
)
