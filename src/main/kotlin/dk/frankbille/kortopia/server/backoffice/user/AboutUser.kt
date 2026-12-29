package dk.frankbille.kortopia.server.backoffice.user

/** What both the page of a user and the one that asks before deleting them show. */
data class AboutUser(
    val user: SignInFacts,
    val person: PersonRow,
    val portfolio: PortfolioNumbers,
    val isThemselves: Boolean,
    /** Why they can't be turned off or deleted. Null when they can. */
    val reasonToKeep: String?,
    val now: Long,
)
