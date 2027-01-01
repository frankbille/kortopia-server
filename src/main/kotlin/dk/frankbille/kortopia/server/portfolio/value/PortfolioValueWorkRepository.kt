package dk.frankbille.kortopia.server.portfolio.value

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** However often a user is marked, the earliest day counts. */
interface PortfolioValueWorkRepository : Repository<PortfolioValueWork, String> {

    @Modifying
    @Query(
        """
        INSERT INTO PortfolioValueWork AS work (userId, revision, gradedRevision, fromDay, marks)
        VALUES (:userId, 0L, 0L, :day, 1L)
        ON CONFLICT (userId) DO UPDATE
        SET marks = work.marks + 1, fromDay = CASE WHEN work.fromDay < :day THEN work.fromDay ELSE :day END
        """,
    )
    fun mark(
        userId: String,
        day: Int,
    )

    /**
     * Keeps all rows until the transaction is over. An `UPDATE` of many takes them in any order, and could then wait for
     * somebody who has two of them and waits for it.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT work.userId FROM PortfolioValueWork work ORDER BY work.userId")
    fun lockAllInOrder(): List<String>

    @Modifying
    @Query(
        """
        UPDATE PortfolioValueWork work
        SET work.marks = work.marks + 1,
            work.fromDay = CASE WHEN work.fromDay < :day THEN work.fromDay ELSE :day END
        """,
    )
    fun markAll(day: Int)

    /** Everybody who has, or had, one of these cards. */
    @Modifying
    @Query(
        """
        UPDATE PortfolioValueWork work
        SET work.marks = work.marks + 1,
            work.fromDay = CASE WHEN work.fromDay < :day THEN work.fromDay ELSE :day END
        WHERE work.userId IN (
            SELECT portfolioCopy.userId FROM PortfolioCopy portfolioCopy WHERE anyOf(portfolioCopy.cardId, :cardIds)
        )
        """,
    )
    fun markOwners(
        cardIds: Array<String>,
        day: Int,
    )

    @Query("SELECT work.userId FROM PortfolioValueWork work WHERE work.fromDay IS NOT NULL")
    fun findMarkedUserIds(): List<String>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.PortfolioValueMarks(work.fromDay, work.marks)
        FROM PortfolioValueWork work
        WHERE work.userId = :userId AND work.fromDay IS NOT NULL
        """,
    )
    fun findMarks(userId: String): PortfolioValueMarks?

    @Query("SELECT work.revision FROM PortfolioValueWork work WHERE work.userId = :userId")
    fun findRevision(userId: String): Long?

    @Query("SELECT work.gradedRevision FROM PortfolioValueWork work WHERE work.userId = :userId")
    fun findGradedRevision(userId: String): Long?

    /** Changes nothing, and keeps the row until the transaction is over. */
    @Modifying
    @Query("UPDATE PortfolioValueWork work SET work.marks = work.marks WHERE work.userId = :userId")
    fun lock(userId: String)

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.PortfolioValueWorkState(
            work.revision, work.gradedRevision, work.marks
        )
        FROM PortfolioValueWork work
        WHERE work.userId = :userId
        """,
    )
    fun findState(userId: String): PortfolioValueWorkState

    @Modifying
    @Query(
        """
        UPDATE PortfolioValueWork work
        SET work.fromDay = NULL, work.revision = :revision, work.gradedRevision = :gradedRevision
        WHERE work.userId = :userId
        """,
    )
    fun finish(
        userId: String,
        revision: Long,
        gradedRevision: Long,
    )
}
