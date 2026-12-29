package dk.frankbille.kortopia.server.session

/** Why somebody didn't get into the backoffice. It is in the address of the sign-in page, and nothing else is. */
enum class BackofficeSignInProblem {
    CANCELLED,
    FAILED,
    AGAIN,
    NOT_ADMINISTRATOR,
    NO_GROUPS,
    ENDED,
    ;

    val parameter: String = name.lowercase().replace('_', '-')
}
