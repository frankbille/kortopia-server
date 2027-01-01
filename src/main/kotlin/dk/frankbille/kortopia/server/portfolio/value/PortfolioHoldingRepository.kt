package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.portfolio.copy.PastCopy
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopy
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyId
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** What a user holds and has held. **Every question is limited to one user's copies.** */
interface PortfolioHoldingRepository : Repository<PortfolioCopy, PortfolioCopyId> {

    /** Also the removed ones: they counted until they were removed. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.HeldCopy(
            portfolioCopy.id, portfolioCopy.cardId, portfolioCopy.version, portfolioCopy.condition,
            portfolioCopy.grading.company, portfolioCopy.grading.grade, portfolioCopy.addedAt,
            portfolioCopy.removedAt
        )
        FROM PortfolioCopy portfolioCopy
        WHERE portfolioCopy.userId = :userId
        """,
    )
    fun findCopies(userId: String): List<HeldCopy>

    /** The oldest first for each copy. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.copy.PastCopy(
            past.id.copyId, past.id.untilAt, past.version, past.condition, past.gradingCompany, past.gradingGrade
        )
        FROM PortfolioCopyPast past
        WHERE past.id.userId = :userId
        ORDER BY past.id.copyId, past.id.untilAt
        """,
    )
    fun findPast(userId: String): List<PastCopy>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.HeldPrice(
            series.source, series.currency, series.market, series.low, portfolioCopy.condition,
            portfolioCopy.grading.company, COUNT(*)
        )
        FROM PortfolioCopy portfolioCopy
            JOIN PriceSeries series
                ON series.cardId = portfolioCopy.cardId AND series.version = portfolioCopy.version
        WHERE portfolioCopy.userId = :userId AND portfolioCopy.removedAt IS NULL
        GROUP BY series.source, series.currency, series.market, series.low, portfolioCopy.condition,
            portfolioCopy.grading.company
        ORDER BY series.source, series.currency
        """,
    )
    fun findHeldPrices(userId: String): List<HeldPrice>
}
