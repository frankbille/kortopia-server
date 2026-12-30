package dk.frankbille.kortopia.server.backoffice.user

data class MovePortfolioPage(
    val from: PortfolioOwnerRow,
    val to: PortfolioOwnerRow,
    /** Why it can't be moved. Null when it can. */
    val reasonNotToMove: String?,
    /** The name that was written isn't that of the user who is to have the cards. */
    val isWrongName: Boolean,
)
