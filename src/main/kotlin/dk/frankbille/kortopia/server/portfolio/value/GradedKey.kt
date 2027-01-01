package dk.frankbille.kortopia.server.portfolio.value

/** What graded copies have a price for: never the one of another version, company or grade. */
data class GradedKey(
    val cardId: String,
    val version: String,
    val company: String,
    val grade: String,
) {

    val cardVersion get() = CardVersion(cardId, version)
}
