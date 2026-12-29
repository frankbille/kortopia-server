package dk.frankbille.kortopia.server.exceptions

/** `Problem` in the contract. */
data class ProblemResponse(
    val status: Int,
    val code: String,
    val detail: String,
)
