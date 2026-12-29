package dk.frankbille.kortopia.server.backoffice.missing

/** The last day a series of a card had an amount. */
data class SeriesLastPriced(
    val cardId: String,
    val day: Int?,
)
