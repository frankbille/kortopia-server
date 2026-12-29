package dk.frankbille.kortopia.server.price.statistics

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface PriceDayWorkRepository : JpaRepository<PriceDayWork, Int> {

    @Modifying
    @Query(
        """
        INSERT INTO PriceDayWork AS work (day, isMarked, isNextDayToFollow, marks, doneAt)
        VALUES (:day, TRUE, TRUE, 1L, 0L)
        ON CONFLICT (day) DO UPDATE SET isMarked = TRUE, isNextDayToFollow = TRUE, marks = work.marks + 1
        """,
    )
    fun mark(day: Int)

    /** The [most] that were worked out longest ago. */
    @Modifying
    @Query(
        """
        UPDATE PriceDayWork work
        SET work.isMarked = TRUE, work.marks = work.marks + 1
        WHERE work.day IN (
            SELECT oldest.day FROM PriceDayWork oldest WHERE oldest.isMarked = FALSE
            ORDER BY oldest.doneAt, oldest.day LIMIT :most
        )
        """,
    )
    fun markOldest(most: Int)

    /** The day after one that turned out to be another. */
    @Modifying
    @Query("UPDATE PriceDayWork work SET work.isMarked = TRUE, work.marks = work.marks + 1 WHERE work.day = :day")
    fun markAgain(day: Int)

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.price.statistics.PriceDayMarks(
            work.day, work.marks, work.isNextDayToFollow
        )
        FROM PriceDayWork work
        WHERE work.isMarked = TRUE
        ORDER BY work.day
        """,
    )
    fun findMarked(limit: Limit): List<PriceDayMarks>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.price.statistics.PriceDayMarks(
            work.day, work.marks, work.isNextDayToFollow
        )
        FROM PriceDayWork work
        WHERE work.day = :day
        """,
    )
    fun findMarks(day: Int): PriceDayMarks?

    /** Days that aren't worked out yet, or whose prices have just become others. */
    @Query(
        """
        SELECT COUNT(*) FROM PriceDayWork work
        WHERE work.isMarked = TRUE AND (work.doneAt = 0 OR work.isNextDayToFollow = TRUE)
        """,
    )
    fun countNotWorkedOut(): Long

    /** Changes nothing, and keeps the row until the transaction is over. */
    @Modifying
    @Query("UPDATE PriceDayWork work SET work.marks = work.marks WHERE work.day = :day")
    fun lock(day: Int)

    @Modifying
    @Query(
        """
        UPDATE PriceDayWork work
        SET work.isMarked = FALSE, work.isNextDayToFollow = FALSE, work.doneAt = :doneAt
        WHERE work.day = :day
        """,
    )
    fun finish(
        day: Int,
        doneAt: Long,
    )
}
