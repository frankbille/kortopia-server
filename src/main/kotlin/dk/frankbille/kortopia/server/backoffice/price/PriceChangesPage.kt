package dk.frankbille.kortopia.server.backoffice.price

data class PriceChangesPage(
    val left: Long,
    val choices: SourceChoices,
    /** Null when there is no source. */
    val comparison: Comparison?,
)
