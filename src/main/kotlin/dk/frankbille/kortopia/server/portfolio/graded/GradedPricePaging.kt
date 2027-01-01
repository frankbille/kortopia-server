package dk.frankbille.kortopia.server.portfolio.graded

/** The last series that was sent, and the last numbers when the first page was read. */
data class GradedPricePaging(
    val afterId: Int,
    val priceRevision: Long,
    val portfolioRevision: Long,
)
