package dk.frankbille.kortopia.server.portfolio.importing

data class PortfolioImportResponse(
    val added: Int,
    val known: Int,
) {

    constructor(result: ImportResult) : this(
        added = result.added,
        known = result.known,
    )
}
