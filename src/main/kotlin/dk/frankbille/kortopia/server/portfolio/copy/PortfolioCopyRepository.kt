package dk.frankbille.kortopia.server.portfolio.copy

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/**
 * **Every question is limited to one user's copies.** Ids are made by phones, so two users may have the same, and nobody
 * must be able to tell.
 */
interface PortfolioCopyRepository : Repository<PortfolioCopy, PortfolioCopyId> {

    /** How many copies the user has now. */
    fun countByUserIdAndRemovedAtIsNull(userId: String): Long

    /** The same for several users. Without those that have none. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.copy.CopyCount(portfolioCopy.userId, COUNT(*))
        FROM PortfolioCopy portfolioCopy
        WHERE anyOf(portfolioCopy.userId, :userIds) AND portfolioCopy.removedAt IS NULL
        GROUP BY portfolioCopy.userId
        """,
    )
    fun countCopies(userIds: Array<String>): List<CopyCount>

    /**
     * Removed ones count too: they are kept, and must not be a way to fill the disk. Those that were moved to another user
     * don't, or somebody whose large portfolio was moved could never add a card again.
     */
    @Query(
        """
        SELECT COUNT(*) FROM PortfolioCopy portfolioCopy
        WHERE portfolioCopy.userId = :userId AND portfolioCopy.removedAt IS DISTINCT FROM $MOVED_AWAY
        """,
    )
    fun countWithRemoved(userId: String): Long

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

    /**
     * The first after a position that had changed by [lastRevision].
     *
     * @param isFromTheStart a phone that has nothing needn't hear of what is removed
     */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.copy.StoredCopy(
            portfolioCopy.id, portfolioCopy.card, portfolioCopy.version, portfolioCopy.condition,
            portfolioCopy.grading, portfolioCopy.addedAt, portfolioCopy.removedAt, portfolioCopy.revision
        )
        FROM PortfolioCopy portfolioCopy
        WHERE portfolioCopy.userId = :userId
            AND portfolioCopy.revision >= :revision AND portfolioCopy.revision <= :lastRevision
            AND (portfolioCopy.revision > :revision OR portfolioCopy.id > :afterId)
            AND (:isFromTheStart = FALSE OR portfolioCopy.removedAt IS NULL)
        ORDER BY portfolioCopy.revision, portfolioCopy.id
        """,
    )
    fun findChanges(
        userId: String,
        revision: Long,
        afterId: String,
        lastRevision: Long,
        isFromTheStart: Boolean,
        limit: Limit,
    ): List<StoredCopy>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.copy.StoredCopyState(
            portfolioCopy.id, portfolioCopy.version, portfolioCopy.condition, portfolioCopy.grading,
            portfolioCopy.removedAt
        )
        FROM PortfolioCopy portfolioCopy
        WHERE portfolioCopy.userId = :userId AND anyOf(portfolioCopy.id, :ids)
        """,
    )
    fun findStates(
        userId: String,
        ids: Array<String>,
    ): List<StoredCopyState>

    /** Those of [ids] that the user has a copy with. */
    @Query(
        """
        SELECT portfolioCopy.id FROM PortfolioCopy portfolioCopy
        WHERE portfolioCopy.userId = :userId AND anyOf(portfolioCopy.id, :ids)
        """,
    )
    fun findExistingIds(
        userId: String,
        ids: Array<String>,
    ): List<String>

    /** When each copy became what it is: at its last change, or else when it was added. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.copy.CopyChangedAt(
            portfolioCopy.id,
            COALESCE(
                (
                    SELECT MAX(past.id.untilAt) FROM PortfolioCopyPast past
                    WHERE past.id.userId = portfolioCopy.userId AND past.id.copyId = portfolioCopy.id
                ),
                portfolioCopy.addedAt
            )
        )
        FROM PortfolioCopy portfolioCopy
        WHERE portfolioCopy.userId = :userId AND anyOf(portfolioCopy.id, :ids)
        """,
    )
    fun findChangeTimes(
        userId: String,
        ids: Array<String>,
    ): List<CopyChangedAt>
}
