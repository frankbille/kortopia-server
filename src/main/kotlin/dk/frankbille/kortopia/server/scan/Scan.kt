package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Embedded
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** What came of holding a card in front of the scanner, and what has been said about it since. */
@Entity
@Table(name = "scan")
class Scan(
    @EmbeddedId
    private val id: ScanId,
    val scannedAt: Long,
    /** The kind of device. */
    val device: String,
    /** The version of the app. */
    val app: String,
    /** What the scanner compared with: the method of the fingerprints, and how many cards. */
    val data: String,
    @Embedded
    val answer: ScannerAnswer,
    revision: Int,
    truth: KnownTruth,
    judgement: Judgement,
) : AssignedIdEntity<ScanId>() {

    /** The number of what is said about it. The highest one counts, in whatever order they come. */
    var revision: Int = revision
        protected set

    @Embedded
    var truth: KnownTruth = truth
        protected set

    @Embedded
    var judgement: Judgement = judgement
        protected set

    /** Where it is counted: the right card, or else the best guess. Null when the scanner had nothing to go by. */
    var aboutCardId: String? = findCard(truth)
        protected set

    override fun getId(): ScanId = id

    fun learn(
        newRevision: Int,
        newTruth: KnownTruth,
        newJudgement: Judgement,
    ) {
        revision = newRevision
        truth = newTruth
        judgement = newJudgement
        aboutCardId = findCard(newTruth)
    }

    private fun findCard(truth: KnownTruth): String? =
        truth.rightCardId
            ?: answer.cardId
            ?: answer.considered.firstOrNull()?.cardId
            ?: answer.offeredCardIds.firstOrNull()
}
