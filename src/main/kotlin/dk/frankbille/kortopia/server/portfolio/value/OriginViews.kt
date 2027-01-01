package dk.frankbille.kortopia.server.portfolio.value

/** The numbers of each source in both views. They are the same objects where no copy counts with a graded price. */
class OriginViews(
    val ordinary: Map<PriceOrigin, OriginSums>,
    val withGraded: Map<PriceOrigin, OriginSums>,
)
