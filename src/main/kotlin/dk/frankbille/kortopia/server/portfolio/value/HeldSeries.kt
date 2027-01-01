package dk.frankbille.kortopia.server.portfolio.value

/** A series of prices of something that is held. */
class HeldSeries(
    val id: Int,
    val cardVersion: CardVersion,
    val origin: PriceOrigin,
    val holdings: List<Holding>,
)
