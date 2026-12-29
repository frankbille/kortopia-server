package dk.frankbille.kortopia.server.portfolio.copy

import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** **Every question is limited to one user's copies.** */
interface PortfolioCopyRepository : Repository<PortfolioCopy, PortfolioCopyId> {

    /** How many copies the user has now. */
    fun countByUserIdAndRemovedAtIsNull(userId: String): Long

    /** How many different cards the user has now. */
    @Query(
        """
        SELECT COUNT(DISTINCT portfolioCopy.cardId) FROM PortfolioCopy portfolioCopy
        WHERE portfolioCopy.userId = :userId AND portfolioCopy.removedAt IS NULL
        """,
    )
    fun countDifferentCards(userId: String): Long

    @Query("SELECT MAX(portfolioCopy.addedAt) FROM PortfolioCopy portfolioCopy WHERE portfolioCopy.userId = :userId")
    fun findLastAddedAt(userId: String): Long?

    @Query("SELECT MAX(portfolioCopy.removedAt) FROM PortfolioCopy portfolioCopy WHERE portfolioCopy.userId = :userId")
    fun findLastRemovedAt(userId: String): Long?
}
