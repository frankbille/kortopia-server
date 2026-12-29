package dk.frankbille.kortopia.server.portfolio.importing

class ImportResult(
    val added: Int,
    /** Copies that were there already, or were twice in the request. */
    val known: Int,
)
