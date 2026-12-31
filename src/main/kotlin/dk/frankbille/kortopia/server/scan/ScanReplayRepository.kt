package dk.frankbille.kortopia.server.scan

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface ScanReplayRepository : JpaRepository<ScanReplay, ScanReplayId> {

    @Query(
        "SELECT replay FROM ScanReplay replay WHERE replay.id.userId = :userId AND anyOf(replay.id.scanId, :scanIds)",
    )
    fun findOfScans(
        userId: String,
        scanIds: Array<String>,
    ): List<ScanReplay>

    @Query("SELECT COUNT(*) FROM ScanReplay replay WHERE replay.id.userId = :userId")
    fun countOfUser(userId: String): Long

    @Query(
        """
        SELECT replay FROM ScanReplay replay
        WHERE replay.id.userId = :userId
        ORDER BY replay.receivedAt, replay.id.scanId, replay.id.app, replay.id.data
        """,
    )
    fun findOldest(
        userId: String,
        limit: Limit,
    ): List<ScanReplay>
}
