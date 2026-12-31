package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.exceptions.ErrorCode
import org.springframework.stereotype.Service
import java.time.Clock

/** Takes in what phones send about scans. What the scanner answered is kept as it was, and what is known about it follows. */
@Service
class ScanIntakeService(
    private val scanReadingService: ScanReadingService,
    private val scanCollectionService: ScanCollectionService,
    private val scanRepository: ScanRepository,
    private val scanReplayRepository: ScanReplayRepository,
    private val judgementService: JudgementService,
    private val scanCleaningService: ScanCleaningService,
    private val clock: Clock,
) {

    fun takeInScans(
        userId: String,
        input: SentScansInput,
    ): TakenScans {
        scanCollectionService.requireReceiving()
        val read = scanReadingService.readScans(input.scans)
        // Of one that is there twice, only the last word counts.
        val scans =
            read.items
                .groupBy { it.id }
                .map { (_, same) -> same.maxBy { it.revision } }
        val count =
            scanCollectionService.write(userId, input.collection) {
                save(userId, scans)
                scanCollectionService.count(userId)
            }
        scanCleaningService.wakeIfTooMany(count)
        return TakenScans(count, read.refused)
    }

    fun takeInReplays(
        userId: String,
        input: SentScanReplaysInput,
    ): TakenScans {
        scanCollectionService.requireReceiving()
        val read = scanReadingService.readReplays(input.replays)
        val replays = read.items.associateBy { ScanReplayId(userId, it.scanId, it.app, it.data) }
        val refused = read.refused.toMutableList()
        val count =
            scanCollectionService.write(userId, input.collection) {
                val scans = findScans(userId, replays.values.map { it.scanId })
                val (known, unknown) = replays.entries.partition { it.key.scanId in scans }
                refused += unknown.map { refuseWithoutScan(it.key.scanId) }
                saveReplays(known.associate { it.toPair() }, scans)
                scanCollectionService.count(userId)
            }
        scanCleaningService.wakeIfTooMany(count)
        return TakenScans(count, refused)
    }

    private fun save(
        userId: String,
        sentScans: List<CheckedScan>,
    ) {
        val scans = findScans(userId, sentScans.map { it.id })
        val (known, new) = sentScans.partition { it.id in scans }

        val newJudgements = judgementService.judge(new.map { AnswerToJudge(it.answer, it.truth) })
        scanRepository.saveAll(new.zip(newJudgements) { sent, judgement -> buildScan(userId, sent, judgement) })

        val news =
            known
                .filter { it.revision > scans.getValue(it.id).revision }
                .associateBy { it.id }
        learn(userId, news, scans)
    }

    /** What is known about a scan is also what its replays are judged by. */
    private fun learn(
        userId: String,
        news: Map<String, CheckedScan>,
        scans: Map<String, Scan>,
    ) {
        if (news.isEmpty()) {
            return
        }
        val changedScans = news.keys.map(scans::getValue)
        val judgements =
            judgementService.judge(changedScans.map { AnswerToJudge(it.answer, news.getValue(it.getId().id).truth) })
        changedScans.zip(judgements).forEach { (scan, judgement) ->
            val sent = news.getValue(scan.getId().id)
            scan.learn(sent.revision, sent.truth, judgement)
        }

        val replays = scanReplayRepository.findOfScans(userId, news.keys.toTypedArray())
        judgementService
            .judge(replays.map { AnswerToJudge(it.answer, news.getValue(it.getId().scanId).truth) })
            .zip(replays) { judgement, replay -> replay.judgeAgain(judgement) }
    }

    private fun saveReplays(
        replays: Map<ScanReplayId, CheckedReplay>,
        scans: Map<String, Scan>,
    ) {
        val existingIds =
            scanReplayRepository
                .findAllById(replays.keys)
                .map { it.getId() }
                .toSet()
        val new = replays.filterKeys { it !in existingIds }
        val judgements =
            judgementService.judge(
                new.map { (id, replay) ->
                    AnswerToJudge(replay.answer, scans.getValue(id.scanId).truth)
                },
            )
        scanReplayRepository.saveAll(
            new.entries.zip(judgements) { (id, replay), judgement ->
                ScanReplay(id, clock.millis(), replay.answer, judgement)
            },
        )
    }

    /** By their ids. */
    private fun findScans(
        userId: String,
        ids: List<String>,
    ): Map<String, Scan> =
        if (ids.isEmpty()) {
            emptyMap()
        } else {
            scanRepository
                .findScans(userId, ids.distinct().toTypedArray())
                .associateBy { it.getId().id }
        }

    private fun buildScan(
        userId: String,
        sent: CheckedScan,
        judgement: Judgement,
    ) = Scan(
        id = ScanId(userId, sent.id),
        scannedAt = sent.scannedAt,
        device = sent.device,
        app = sent.app,
        data = sent.data,
        answer = sent.answer,
        revision = sent.revision,
        truth = sent.truth,
        judgement = judgement,
    )

    private fun refuseWithoutScan(scanId: String) =
        RefusedScan(scanId, ErrorCode.UNKNOWN_SCAN.code, "The server doesn't have that scan")
}
