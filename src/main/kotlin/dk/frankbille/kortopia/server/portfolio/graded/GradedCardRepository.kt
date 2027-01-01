package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopy
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyId
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** The questions about portfolios that aren't limited to a user. Their answers say nothing about who has what. */
interface GradedCardRepository : Repository<PortfolioCopy, PortfolioCopyId> {

    @Query(
        """
        SELECT DISTINCT new dk.frankbille.kortopia.server.portfolio.graded.GradedCard(
            held.cardId, held.version, held.grading.company, held.grading.grade
        )
        FROM PortfolioCopy held
        JOIN Card card ON card.id = held.cardId
        WHERE held.removedAt IS NULL AND held.grading.company IS NOT NULL AND card.isRemoved = FALSE
        ORDER BY held.cardId, held.version, held.grading.company, held.grading.grade
        """,
    )
    fun findHeld(): List<GradedCard>

    /** As [findHeld], but only those that no source has an amount for. */
    @Query(
        """
        SELECT DISTINCT new dk.frankbille.kortopia.server.portfolio.graded.GradedCard(
            held.cardId, held.version, held.grading.company, held.grading.grade
        )
        FROM PortfolioCopy held
        JOIN Card card ON card.id = held.cardId
        WHERE held.removedAt IS NULL AND held.grading.company IS NOT NULL AND card.isRemoved = FALSE
            AND NOT EXISTS (
                SELECT series.id FROM GradedPriceSeries series
                WHERE series.cardId = held.cardId AND series.version = held.version
                    AND series.company = held.grading.company AND series.grade = held.grading.grade
                    AND (series.market IS NOT NULL OR series.low IS NOT NULL)
            )
        ORDER BY held.cardId, held.version, held.grading.company, held.grading.grade
        """,
    )
    fun findHeldWithoutPrice(): List<GradedCard>
}
