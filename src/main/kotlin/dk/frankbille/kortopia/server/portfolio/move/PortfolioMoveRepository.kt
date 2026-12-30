package dk.frankbille.kortopia.server.portfolio.move

import dk.frankbille.kortopia.server.portfolio.copy.MOVED_AWAY
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopy
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyId
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** For a question with a `PortfolioCopy portfolioCopy`: everything the user has or had, but what was moved from them before. */
private const val IS_TO_BE_MOVED =
    "(portfolioCopy.userId = :fromUserId AND portfolioCopy.removedAt IS DISTINCT FROM $MOVED_AWAY)"

/**
 * The steps of a move, with `PortfolioCopyBatchRepository.copyToUser`. The database copies the rows, so that a large portfolio
 * takes no memory here. Only while both users are locked.
 */
interface PortfolioMoveRepository : Repository<PortfolioCopy, PortfolioCopyId> {

    /**
     * For the rest of the transaction, the database matches copies with what they were by sorting or hashing them. It chooses
     * by what it last counted, and a user whose rows came after that has none as far as it knows. Then it compared every row
     * of the one with every row of the other, and a large portfolio took more than ten minutes.
     */
    @Query("SELECT function('set_config', 'enable_nestloop', 'off', TRUE)")
    fun matchWithoutComparingAll(): String

    /** How many copies the other user has afterwards, with those that were removed. The two may have some of the same. */
    @Query(
        """
        SELECT COUNT(DISTINCT portfolioCopy.id) FROM PortfolioCopy portfolioCopy
        WHERE $IS_TO_BE_MOVED
            OR (portfolioCopy.userId = :toUserId AND portfolioCopy.removedAt IS DISTINCT FROM $MOVED_AWAY)
        """,
    )
    fun countAfterwards(
        fromUserId: String,
        toUserId: String,
    ): Long

    /**
     * What the user has removed counts in no day any more, as when it was gone on the day it came. The copies stay, and can
     * be restored.
     */
    @Modifying
    @Query(
        """
        UPDATE PortfolioCopy portfolioCopy SET portfolioCopy.removedAt = portfolioCopy.addedAt
        WHERE portfolioCopy.userId = :userId AND portfolioCopy.removedAt > portfolioCopy.addedAt
        """,
    )
    fun forgetWhenRemoved(userId: String)

    /** What the other user's copies were, for those that are written over when the copies are moved. */
    @Modifying
    @Query(
        """
        DELETE FROM PortfolioCopyPast past
        WHERE past.id.userId = :toUserId AND past.id.copyId IN (
            SELECT portfolioCopy.id FROM PortfolioCopy portfolioCopy WHERE $IS_TO_BE_MOVED
        )
        """,
    )
    fun deletePastOfSameCopies(
        fromUserId: String,
        toUserId: String,
    )

    @Modifying
    @Query(
        """
        INSERT INTO PortfolioCopyPast (
            id.userId, id.copyId, id.untilAt, version, condition, gradingCompany, gradingGrade
        )
        SELECT :toUserId, past.id.copyId, past.id.untilAt, past.version, past.condition, past.gradingCompany,
            past.gradingGrade
        FROM PortfolioCopyPast past
        WHERE past.id.userId = :fromUserId AND past.id.copyId IN (
            SELECT portfolioCopy.id FROM PortfolioCopy portfolioCopy WHERE $IS_TO_BE_MOVED
        )
        """,
    )
    fun copyPast(
        fromUserId: String,
        toUserId: String,
    )

    @Modifying
    @Query("DELETE FROM PortfolioCopyPast past WHERE past.id.userId = :userId")
    fun deletePast(userId: String)

    /** The last step: afterwards nothing is to be moved. */
    @Modifying
    @Query(
        """
        UPDATE PortfolioCopy portfolioCopy
        SET portfolioCopy.removedAt = $MOVED_AWAY, portfolioCopy.revision = :revision
        WHERE $IS_TO_BE_MOVED
        """,
    )
    fun markMovedAway(
        fromUserId: String,
        revision: Long,
    )
}
