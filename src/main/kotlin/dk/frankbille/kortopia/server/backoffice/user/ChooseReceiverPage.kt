package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.backoffice.Paging

/** Whom to move a portfolio to. */
data class ChooseReceiverPage(
    val from: PortfolioOwnerRow,
    /** Everybody, also those who can't be chosen, so that it is seen why. */
    val people: List<PortfolioOwnerRow>,
    val paging: Paging,
    val now: Long,
)
