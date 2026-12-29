package dk.frankbille.kortopia.server.portfolio.importing

/** A bad entry is named in the answer, so it may be missing anything here: see [PortfolioImportEntryInput]. */
data class PortfolioImportInput(
    val entries: List<PortfolioImportEntryInput?>,
)
