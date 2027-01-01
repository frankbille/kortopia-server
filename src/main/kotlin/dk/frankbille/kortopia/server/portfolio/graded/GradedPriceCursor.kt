package dk.frankbille.kortopia.server.portfolio.graded

/**
 * What a phone has of the prices and of its own copies: everything up to [priceRevision] and [portfolioRevision]. In the
 * middle of several pages, [paging] says how far they have come.
 */
data class GradedPriceCursor(
    val priceRevision: Long,
    val portfolioRevision: Long,
    val paging: GradedPricePaging?,
)
