package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.scan.Scan
import dk.frankbille.kortopia.server.scan.ScanId
import org.springframework.data.domain.Limit
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

private const val OUTCOME = "scan.judgement.outcome"
private const val RIGHT = "dk.frankbille.kortopia.server.scan.ScanOutcome.RIGHT"
private const val SAME_PICTURE = "dk.frankbille.kortopia.server.scan.ScanOutcome.SAME_PICTURE"
private const val WRONG = "dk.frankbille.kortopia.server.scan.ScanOutcome.WRONG"
private const val ASKED = "dk.frankbille.kortopia.server.scan.ScanOutcome.ASKED"
private const val GAVE_UP = "dk.frankbille.kortopia.server.scan.ScanOutcome.GAVE_UP"
private const val OTHER_NUMBER = "dk.frankbille.kortopia.server.scan.NumberReading.OTHER"

/** What [ScanGroup] has after its key. */
private const val COUNTS =
    """
    COUNT(*), COUNT(DISTINCT scan.aboutCardId),
    COUNT(DISTINCT CASE WHEN $OUTCOME IN ($RIGHT, $SAME_PICTURE, $WRONG) THEN scan.aboutCardId END),
    COUNT(CASE WHEN $OUTCOME = $RIGHT THEN 1 END),
    COUNT(CASE WHEN $OUTCOME = $SAME_PICTURE THEN 1 END),
    COUNT(CASE WHEN $OUTCOME = $WRONG THEN 1 END),
    COUNT(CASE WHEN $OUTCOME = $ASKED THEN 1 END),
    COUNT(CASE WHEN $OUTCOME = $GAVE_UP THEN 1 END),
    COUNT(CASE WHEN $OUTCOME IN ($RIGHT, $SAME_PICTURE, $WRONG) AND scan.judgement.numberReading = $OTHER_NUMBER
        THEN 1 END)
    """
private const val GROUP = "dk.frankbille.kortopia.server.backoffice.scan.ScanGroup"

/** With no version of the app chosen, [ScanCountRepository] counts all. */
private const val OF_APP = "(:isAnyApp = TRUE OR scan.app = :app)"

/** Answers by one rule where it is known whether they were right, or those where the scanner asked and it is known what was. */
private const val MEASURED =
    """
    $OF_APP AND (
        (:isAsked = FALSE AND scan.answer.rule = :rule AND $OUTCOME IN ($RIGHT, $WRONG))
        OR (:isAsked = TRUE AND $OUTCOME = $ASKED AND scan.truth.rightCardId IS NOT NULL)
    )
    """
private const val IS_RIGHT =
    "CASE WHEN $OUTCOME = $RIGHT OR ($OUTCOME = $ASKED AND scan.judgement.rightPlace = 1) THEN TRUE ELSE FALSE END"
private const val MEASURED_COUNT = "dk.frankbille.kortopia.server.backoffice.scan.MeasuredCount"

private const val MIXED =
    """
    $OF_APP AND scan.judgement.mixedCardId IS NOT NULL
        AND (:isAnyPicture = TRUE OR scan.judgement.isSamePicture = :isSamePicture)
    """
private const val FIRST_CARD = "LEAST(scan.judgement.mixedCardId, scan.truth.rightCardId)"
private const val SECOND_CARD = "GREATEST(scan.judgement.mixedCardId, scan.truth.rightCardId)"

/** Counts the scans of everybody together. **Nothing here may ask for a user, or give one.** */
interface ScanCountRepository : Repository<Scan, ScanId> {

    @Query("SELECT scan.app FROM Scan scan GROUP BY scan.app ORDER BY MAX(scan.scannedAt) DESC, scan.app")
    fun findNewestApps(limit: Limit): List<String>

    @Query("SELECT new $GROUP(CAST(NULL AS String), $COUNTS) FROM Scan scan WHERE $OF_APP")
    fun countAll(
        isAnyApp: Boolean,
        app: String,
    ): ScanGroup

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.scan.AskedCount(
            COUNT(*),
            COUNT(CASE WHEN scan.judgement.rightPlace = 1 THEN 1 END),
            COUNT(CASE WHEN scan.judgement.rightPlace IS NULL THEN 1 END),
            COUNT(DISTINCT scan.aboutCardId)
        )
        FROM Scan scan
        WHERE $OF_APP AND $OUTCOME = $ASKED AND scan.truth.rightCardId IS NOT NULL
        """,
    )
    fun countAsked(
        isAnyApp: Boolean,
        app: String,
    ): AskedCount

    @Query(
        """
        SELECT new $GROUP(scan.answer.rule, $COUNTS) FROM Scan scan
        WHERE $OF_APP AND scan.answer.rule IS NOT NULL
        GROUP BY scan.answer.rule ORDER BY COUNT(*) DESC, scan.answer.rule
        """,
    )
    fun countByRule(
        isAnyApp: Boolean,
        app: String,
    ): List<ScanGroup>

    @Query(
        """
        SELECT new $GROUP(scan.device, $COUNTS) FROM Scan scan
        WHERE $OF_APP
        GROUP BY scan.device ORDER BY COUNT(*) DESC, scan.device
        """,
    )
    fun countByDevice(
        isAnyApp: Boolean,
        app: String,
    ): List<ScanGroup>

    @Query(
        """
        SELECT new $GROUP(card.language, $COUNTS) FROM Scan scan LEFT JOIN Card card ON card.id = scan.aboutCardId
        WHERE $OF_APP
        GROUP BY card.language ORDER BY COUNT(*) DESC, card.language
        """,
    )
    fun countByLanguage(
        isAnyApp: Boolean,
        app: String,
    ): List<ScanGroup>

    @Query(
        """
        SELECT new $GROUP(card.setId, $COUNTS) FROM Scan scan LEFT JOIN Card card ON card.id = scan.aboutCardId
        WHERE $OF_APP
        GROUP BY card.setId ORDER BY COUNT(*) DESC, card.setId
        """,
    )
    fun countBySet(
        isAnyApp: Boolean,
        app: String,
    ): List<ScanGroup>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.scan.ScannedSet(cardSet.id, cardSet.body)
        FROM CardSet cardSet WHERE cardSet.id IN :ids
        """,
    )
    fun findSets(ids: Collection<String>): List<ScannedSet>

    @Query(
        """
        SELECT new $MEASURED_COUNT(scan.answer.similarity, $IS_RIGHT, COUNT(*)) FROM Scan scan
        WHERE $MEASURED AND scan.answer.similarity IS NOT NULL
        GROUP BY scan.answer.similarity, $IS_RIGHT
        """,
    )
    fun countSimilarities(
        isAnyApp: Boolean,
        app: String,
        isAsked: Boolean,
        rule: String,
    ): List<MeasuredCount>

    @Query(
        """
        SELECT new $MEASURED_COUNT(scan.answer.margin, $IS_RIGHT, COUNT(*)) FROM Scan scan
        WHERE $MEASURED AND scan.answer.margin IS NOT NULL
        GROUP BY scan.answer.margin, $IS_RIGHT
        """,
    )
    fun countMargins(
        isAnyApp: Boolean,
        app: String,
        isAsked: Boolean,
        rule: String,
    ): List<MeasuredCount>

    @Query(
        """
        SELECT new $MEASURED_COUNT(scan.answer.frames, $IS_RIGHT, COUNT(*)) FROM Scan scan
        WHERE $MEASURED AND scan.answer.frames IS NOT NULL
        GROUP BY scan.answer.frames, $IS_RIGHT
        """,
    )
    fun countFrames(
        isAnyApp: Boolean,
        app: String,
        isAsked: Boolean,
        rule: String,
    ): List<MeasuredCount>

    @Query(
        """
        SELECT COUNT(*) FROM (
            SELECT $FIRST_CARD AS firstId, $SECOND_CARD AS secondId FROM Scan scan
            WHERE $MIXED
            GROUP BY $FIRST_CARD, $SECOND_CARD
        ) pair
        """,
    )
    fun countMixedPairs(
        isAnyApp: Boolean,
        app: String,
        isAnyPicture: Boolean,
        isSamePicture: Boolean,
    ): Long

    /** The most often first. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.scan.MixedPair(
            $FIRST_CARD, $SECOND_CARD, COUNT(*),
            COUNT(CASE WHEN $OUTCOME <> $ASKED THEN 1 END),
            COUNT(CASE WHEN $OUTCOME = $ASKED THEN 1 END),
            COUNT(CASE WHEN scan.judgement.isSamePicture = TRUE THEN 1 END)
        )
        FROM Scan scan
        WHERE $MIXED
        GROUP BY $FIRST_CARD, $SECOND_CARD
        ORDER BY COUNT(*) DESC, $FIRST_CARD, $SECOND_CARD
        """,
    )
    fun findMixedPairs(
        isAnyApp: Boolean,
        app: String,
        isAnyPicture: Boolean,
        isSamePicture: Boolean,
        pageable: Pageable,
    ): List<MixedPair>
}
