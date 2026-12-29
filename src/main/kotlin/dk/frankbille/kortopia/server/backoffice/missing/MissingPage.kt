package dk.frankbille.kortopia.server.backoffice.missing

/** Everything that is missing, by language. */
data class MissingPage(
    val rows: List<MissingRow>,
)
