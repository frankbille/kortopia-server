package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.scan.ScanReplay
import dk.frankbille.kortopia.server.scan.ScanReplayId
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** The same scans with two versions of the scanner. */
private const val BOTH =
    """
    FROM ScanReplay older JOIN ScanReplay newer
        ON newer.id.userId = older.id.userId AND newer.id.scanId = older.id.scanId
    """
private const val OF_THE_TWO =
    """
    WHERE older.id.app = :olderApp AND older.id.data = :olderData AND newer.id.app = :newerApp AND newer.id.data = :newerData
    """

/** Counts the replays of everybody together. **Nothing here may ask for a user, or give one.** */
interface ReplayCountRepository : Repository<ScanReplay, ScanReplayId> {

    /** Those that came last first. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.scan.ScannerVersion(
            replay.id.app, replay.id.data, COUNT(*), MAX(replay.receivedAt)
        )
        FROM ScanReplay replay
        GROUP BY replay.id.app, replay.id.data
        ORDER BY MAX(replay.receivedAt) DESC, replay.id.app DESC, replay.id.data DESC
        """,
    )
    fun findNewestVersions(limit: Limit): List<ScannerVersion>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.scan.OutcomePair(
            older.judgement.outcome, newer.judgement.outcome, COUNT(*)
        )
        $BOTH $OF_THE_TWO
        GROUP BY older.judgement.outcome, newer.judgement.outcome
        """,
    )
    fun compare(
        olderApp: String,
        olderData: String,
        newerApp: String,
        newerData: String,
    ): List<OutcomePair>

    @Query(
        """
        SELECT COUNT(DISTINCT scan.aboutCardId)
        $BOTH JOIN Scan scan ON scan.id.userId = older.id.userId AND scan.id.id = older.id.scanId
        $OF_THE_TWO
        """,
    )
    fun countCards(
        olderApp: String,
        olderData: String,
        newerApp: String,
        newerData: String,
    ): Long
}
