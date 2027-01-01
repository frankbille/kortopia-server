package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopy
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyId
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** The one question about portfolios that isn't limited to a user. Its answer says nothing about who has what. */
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
}
