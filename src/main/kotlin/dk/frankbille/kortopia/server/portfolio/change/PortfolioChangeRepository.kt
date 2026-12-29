package dk.frankbille.kortopia.server.portfolio.change

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface PortfolioChangeRepository : JpaRepository<PortfolioChange, PortfolioChangeId> {

    @Query(
        """
        SELECT MAX(portfolioChange.receivedAt) FROM PortfolioChange portfolioChange
        WHERE portfolioChange.id.userId = :userId
        """,
    )
    fun findLastReceivedAt(userId: String): Long?

    /** Those of [ids] that the user has sent before. */
    @Query(
        """
        SELECT portfolioChange.id.id FROM PortfolioChange portfolioChange
        WHERE portfolioChange.id.userId = :userId AND anyOf(portfolioChange.id.id, :ids)
        """,
    )
    fun findReceivedIds(
        userId: String,
        ids: Array<String>,
    ): List<String>

    @Modifying
    @Query("DELETE FROM PortfolioChange portfolioChange WHERE portfolioChange.receivedAt < :before")
    fun deleteReceivedBefore(before: Long)
}
