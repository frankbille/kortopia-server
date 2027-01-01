package dk.frankbille.kortopia.server.portfolio.value

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** As [PortfolioValueRepository], for the days with graded prices. **Every question is limited to one user's days.** */
interface PortfolioGradedValueRepository : Repository<PortfolioGradedValue, PortfolioValueId> {

    /** The first after a position that had changed by [lastRevision]. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.ChangedValueDay(
            stored.id.source, stored.id.currency, stored.id.day, stored.value, stored.copies, stored.unpriced,
            stored.olderPrice, stored.fromPrices, stored.fromCards, stored.revision, stored.graded
        )
        FROM PortfolioGradedValue stored
        WHERE stored.id.userId = :userId AND stored.revision <= :lastRevision
            AND (stored.revision, stored.id.day, stored.id.source, stored.id.currency)
                > (:revision, :day, :source, :currency)
        ORDER BY stored.revision, stored.id.day, stored.id.source, stored.id.currency
        """,
    )
    fun findChanges(
        userId: String,
        lastRevision: Long,
        revision: Long,
        day: Int,
        source: String,
        currency: String,
        limit: Limit,
    ): List<ChangedValueDay>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.ChangedValueDay(
            stored.id.source, stored.id.currency, stored.id.day, stored.value, stored.copies, stored.unpriced,
            stored.olderPrice, stored.fromPrices, stored.fromCards, stored.revision, stored.graded
        )
        FROM PortfolioGradedValue stored
        WHERE stored.id.userId = :userId AND stored.id.day >= :firstDay
        """,
    )
    fun findFrom(
        userId: String,
        firstDay: Int,
    ): List<ChangedValueDay>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.OriginFirstDay(
            stored.id.source, stored.id.currency, MIN(stored.id.day)
        )
        FROM PortfolioGradedValue stored
        WHERE stored.id.userId = :userId
        GROUP BY stored.id.source, stored.id.currency
        """,
    )
    fun findFirstDays(userId: String): List<OriginFirstDay>
}
