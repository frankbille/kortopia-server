package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopy
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyId
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

interface PortfolioLanguageRepository : Repository<PortfolioCopy, PortfolioCopyId> {

    /** Of the copies the user has now. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.user.LanguageCount(card.language, COUNT(*))
        FROM PortfolioCopy portfolioCopy LEFT JOIN Card card ON card.id = portfolioCopy.cardId
        WHERE portfolioCopy.userId = :userId AND portfolioCopy.removedAt IS NULL
        GROUP BY card.language
        """,
    )
    fun countByLanguage(userId: String): List<LanguageCount>
}
