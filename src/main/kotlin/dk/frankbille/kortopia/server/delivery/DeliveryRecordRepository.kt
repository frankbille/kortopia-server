package dk.frankbille.kortopia.server.delivery

import org.springframework.data.domain.Limit
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface DeliveryRecordRepository : JpaRepository<DeliveryRecord, String> {

    @Query(
        """
        SELECT record.id
        FROM DeliveryRecord record
        WHERE record.kind = :kind AND record.keyId = :keyId AND record.outcome = :outcome
            AND record.beganAt > :beganAfter AND record.endedAt >= :endedSince
        ORDER BY record.beganAt DESC
        """,
    )
    fun findIdsNewestFirst(
        kind: String,
        keyId: String,
        outcome: String,
        beganAfter: Long,
        endedSince: Long,
        limit: Limit,
    ): List<String>

    /** Keeps the row until the transaction is over, so two requests can't number their refused lines the same. */
    @Modifying
    @Query(
        """
        UPDATE DeliveryRecord record
        SET record.requests = record.requests + 1,
            record.endedAt = :endedAt,
            record.added = record.added + :added,
            record.changed = record.changed + :changed,
            record.unchanged = record.unchanged + :unchanged,
            record.removed = record.removed + :removed,
            record.refused = record.refused + :refused
        WHERE record.id = :id
        """,
    )
    fun addRequest(
        id: String,
        endedAt: Long,
        added: Int,
        changed: Int,
        unchanged: Int,
        removed: Int,
        refused: Int,
    ): Int

    @Query("SELECT record.refused FROM DeliveryRecord record WHERE record.id = :id")
    fun findRefused(id: String): Int

    @Query("SELECT record.beganAt FROM DeliveryRecord record ORDER BY record.beganAt DESC, record.id DESC")
    fun findBeginningsNewestFirst(pageable: Pageable): List<Long>

    @Modifying
    @Query("DELETE FROM DeliveryRecord record WHERE record.beganAt < :beganBefore")
    fun deleteOlderThan(beganBefore: Long)
}
