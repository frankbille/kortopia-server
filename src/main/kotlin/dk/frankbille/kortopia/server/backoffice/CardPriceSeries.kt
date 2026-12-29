package dk.frankbille.kortopia.server.backoffice

/** The days of one version of a card from one source. */
data class CardPriceSeries(
    val version: String,
    val origin: Origin,
    val points: List<PricePoint>,
)
