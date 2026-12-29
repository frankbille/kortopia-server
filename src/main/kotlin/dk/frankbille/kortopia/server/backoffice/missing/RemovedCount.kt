package dk.frankbille.kortopia.server.backoffice.missing

/** How many cards are removed in one language. */
data class RemovedCount(
    val language: String,
    val cards: Long,
)
