package dk.frankbille.kortopia.server.scan

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface ScanRepository : JpaRepository<Scan, ScanId> {

    @Query("SELECT scan FROM Scan scan WHERE scan.id.userId = :userId AND anyOf(scan.id.id, :ids)")
    fun findScans(
        userId: String,
        ids: Array<String>,
    ): List<Scan>

    @Query("SELECT COUNT(*) FROM Scan scan WHERE scan.id.userId = :userId")
    fun countOfUser(userId: String): Long

    /** The replays of them go too. */
    @Modifying
    @Query("DELETE FROM Scan scan WHERE scan.id.userId = :userId")
    fun deleteOfUser(userId: String)

    /** Of those that are too old, or more than a user may have: the oldest [limit] at most. */
    @Query(
        """
        SELECT scan.id.id FROM Scan scan
        WHERE scan.id.userId = :userId AND scan.scannedAt < :before
        ORDER BY scan.scannedAt, scan.id.id
        LIMIT :limit
        """,
    )
    fun findScannedBefore(
        userId: String,
        before: Long,
        limit: Int,
    ): List<String>

    @Query(
        """
        SELECT scan.id.id FROM Scan scan
        WHERE scan.id.userId = :userId
        ORDER BY scan.scannedAt, scan.id.id
        LIMIT :limit
        """,
    )
    fun findOldest(
        userId: String,
        limit: Int,
    ): List<String>

    @Modifying
    @Query("DELETE FROM Scan scan WHERE scan.id.userId = :userId AND anyOf(scan.id.id, :ids)")
    fun deleteScans(
        userId: String,
        ids: Array<String>,
    )
}
