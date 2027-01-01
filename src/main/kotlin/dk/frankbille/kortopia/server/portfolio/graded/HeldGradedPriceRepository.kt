package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.price.graded.GradedPriceSeries
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** **Every question is limited to one user's copies**: that there is a price says that somebody has the card graded. */
interface HeldGradedPriceRepository : Repository<GradedPriceSeries, Int> {

    /**
     * The series of the cards that the user has now, after [afterId], where the price changed after [priceRevision] or a
     * copy of the card after [portfolioRevision].
     */
    @Query(
        """
        SELECT series FROM GradedPriceSeries series
        WHERE series.id > :afterId AND EXISTS (
            SELECT held.id FROM PortfolioCopy held
            WHERE held.userId = :userId AND held.cardId = series.cardId AND held.removedAt IS NULL
                AND (series.revision > :priceRevision OR held.revision > :portfolioRevision)
        )
        ORDER BY series.id
        """,
    )
    fun findChanges(
        userId: String,
        priceRevision: Long,
        portfolioRevision: Long,
        afterId: Int,
        limit: Limit,
    ): List<GradedPriceSeries>
}
