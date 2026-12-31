package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Embedded
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/**
 * What a version of the scanner answered for the picture that the phone has saved of a scan. It can't be compared with the
 * [Scan] itself, where the scanner saw many frames, but only with another replay.
 */
@Entity
@Table(name = "scan_replay")
class ScanReplay(
    @EmbeddedId
    private val id: ScanReplayId,
    val receivedAt: Long,
    @Embedded
    val answer: ScannerAnswer,
    judgement: Judgement,
) : AssignedIdEntity<ScanReplayId>() {

    @Embedded
    var judgement: Judgement = judgement
        protected set

    override fun getId(): ScanReplayId = id

    /** Something else is known about the scan now. */
    fun judgeAgain(newJudgement: Judgement) {
        judgement = newJudgement
    }
}
