package dk.frankbille.kortopia.server.portfolio.value

/** What one user holds and has held. The graded copies are in both. */
class CardHoldings(
    val all: Map<CardVersion, List<Holding>>,
    val graded: Map<GradedKey, Holding>,
)
