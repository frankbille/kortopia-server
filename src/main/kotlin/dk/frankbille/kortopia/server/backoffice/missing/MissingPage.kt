package dk.frankbille.kortopia.server.backoffice.missing

/** Everything that is missing, by language, and how many graded cards have no price. */
data class MissingPage(
    val rows: List<MissingRow>,
    val gradedWithoutPrice: Long,
)
