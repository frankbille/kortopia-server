package dk.frankbille.kortopia.server.portfolio.change

import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

interface PortfolioChangeRepository : Repository<PortfolioChange, PortfolioChangeId> {

    @Query(
        """
        SELECT MAX(portfolioChange.receivedAt) FROM PortfolioChange portfolioChange
        WHERE portfolioChange.userId = :userId
        """,
    )
    fun findLastReceivedAt(userId: String): Long?
}
