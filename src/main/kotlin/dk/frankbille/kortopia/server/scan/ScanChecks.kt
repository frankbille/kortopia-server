package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.card.isCatalogId
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.portfolio.copy.checkTime
import dk.frankbille.kortopia.server.portfolio.copy.checkUuid
import kotlin.math.roundToInt

/*
 * What a phone sends about a scan. **No text gets in that could be anything else than what it should be**: the camera may
 * have read something in the room. So each has a narrow form, and the ids are only taken when the server has the card.
 * The patterns are the same as in the contract.
 */

private val APP = Regex("""[0-9]{1,5}(\.[0-9]{1,5}){0,3}( \([0-9]{1,10}(\.[0-9]{1,5}){0,2}\))?""")
private val SYSTEM = Regex("""[0-9]{1,4}(\.[0-9]{1,4}){0,3}""")
private val DEVICE = Regex("[A-Za-z]{1,20}[0-9]{1,3}(,[0-9]{1,3}|_[0-9]{1,3})?")
private val DATA = Regex("[a-z0-9]+(-[a-z0-9]+){0,5}/[0-9]{1,8}")
private val RULE = Regex("[a-z][A-Za-z0-9]*")
private val NUMBER = Regex("([A-Z]{1,4} ?)?[0-9]{1,3}[a-z]?(/[A-Z]{0,4}[0-9]{1,3})?|[0-9]{1,3}/[A-Z]{1,3}-P")

private const val LONGEST_APP = 40
private const val LONGEST_SYSTEM = 20
private const val LONGEST_DEVICE = 30
private const val LONGEST_DATA = 50
private const val LONGEST_RULE = 30
private const val LONGEST_NUMBER = 12
private const val MOST_CARDS = 12
private const val MOST_NUMBERS = 12
private const val HIGHEST_COUNT = 1_000_000

/** The numbers of a fingerprint are rounded, so a picture can be a little more than the same as itself. */
private const val HIGHEST_SIMILARITY = 1.01
private const val SAME = 1.0

/** Similarities are saved in ten-thousandths. */
private const val STEPS = 10_000

/** @param now a phone whose clock is ahead can't have scanned anything later than that */
fun checkScan(
    input: SentScanInput,
    now: Long,
): CheckedScan {
    val truth =
        Truth.find(input.truth)
            ?: throw InvalidInputException("truth must be one of ${Truth.entries.joinToString { it.code }}")
    if (truth.hasRightCard != (input.rightCard != null)) {
        throw InvalidInputException("rightCard goes with truth confirmed and corrected, and only with them")
    }
    return CheckedScan(
        id = checkUuid(input.id, "id"),
        revision = checkCount(input.revision, "revision"),
        scannedAt = minOf(checkTime(input.at, "at"), now),
        app = checkForm(input.app, "app", APP, LONGEST_APP),
        device = checkForm(input.device, "device", DEVICE, LONGEST_DEVICE),
        data = checkForm(input.data, "data", DATA, LONGEST_DATA),
        answer = checkAnswer(input, input.frames?.let { checkCount(it, "frames") }),
        truth = KnownTruth(truth, input.rightCard?.let { checkCardId(it, "rightCard") }),
    )
}

fun checkReplay(input: SentScanReplayInput): CheckedReplay =
    CheckedReplay(
        scanId = checkUuid(input.scan, "scan"),
        app = checkForm(input.app, "app", APP, LONGEST_APP),
        data = checkForm(input.data, "data", DATA, LONGEST_DATA),
        answer = checkAnswer(input, frames = null),
    )

private fun checkAnswer(
    input: SentAnswer,
    frames: Int?,
): ScannerAnswer {
    val kind =
        AnswerKind.find(input.answer)
            ?: throw InvalidInputException("answer must be one of ${AnswerKind.entries.joinToString { it.code }}")
    val isCard = kind == AnswerKind.CARD
    if (isCard != (input.card != null) || isCard != (input.rule != null)) {
        throw InvalidInputException("card and rule go with answer card, and only with that")
    }
    val offeredCardIds = checkCardIds(input.cards.orEmpty())
    if ((kind == AnswerKind.ASKED) != offeredCardIds.isNotEmpty()) {
        throw InvalidInputException("cards goes with answer asked, and only with that")
    }
    val cardId = input.card?.let { checkCardId(it, "card") }
    val considered = checkConsidered(input.considered.orEmpty())
    val nearest = if (cardId == null) considered.firstOrNull() else considered.firstOrNull { it.cardId == cardId }
    val next = considered.firstOrNull { it != nearest }
    return ScannerAnswer(
        system = checkForm(input.system, "system", SYSTEM, LONGEST_SYSTEM),
        kind = kind,
        cardId = cardId,
        rule = input.rule?.let { checkForm(it, "rule", RULE, LONGEST_RULE) },
        frames = frames,
        offeredCardIds = offeredCardIds,
        considered = considered,
        numbers = checkNumbers(input.numbers.orEmpty()),
        similarity = nearest?.similarity,
        margin = if (nearest == null || next == null) null else nearest.similarity - next.similarity,
    )
}

private fun checkCardIds(cardIds: List<String?>): List<String> {
    if (cardIds.size > MOST_CARDS) {
        throw InvalidInputException("cards has at most $MOST_CARDS cards")
    }
    return cardIds.map { checkCardId(it, "cards") }.distinct()
}

/** The most alike first. */
private fun checkConsidered(cards: List<ConsideredCardInput?>): List<ConsideredCard> {
    if (cards.size > MOST_CARDS) {
        throw InvalidInputException("considered has at most $MOST_CARDS cards")
    }
    val checked =
        cards.map {
            ConsideredCard(
                checkCardId(it?.card, "considered.card"),
                checkSimilarity(it?.similarity),
            )
        }
    if (checked.distinctBy { it.cardId }.size < checked.size) {
        throw InvalidInputException("considered has a card twice")
    }
    return checked.sortedByDescending { it.similarity }
}

/** What isn't a number at all isn't in the range either. */
private fun checkSimilarity(similarity: Double?): Int {
    if (similarity == null || similarity !in -HIGHEST_SIMILARITY..HIGHEST_SIMILARITY) {
        throw InvalidInputException("considered.similarity must be from -1 to 1")
    }
    return (similarity.coerceIn(-SAME, SAME) * STEPS).roundToInt()
}

private fun checkNumbers(numbers: List<String?>): List<String> {
    if (numbers.size > MOST_NUMBERS) {
        throw InvalidInputException("numbers has at most $MOST_NUMBERS numbers")
    }
    return numbers.map { checkForm(it, "numbers", NUMBER, LONGEST_NUMBER) }.distinct()
}

private fun checkCardId(
    cardId: String?,
    name: String,
): String = cardId?.takeIf(::isCatalogId) ?: throw InvalidInputException("$name must be the id of a card")

private fun checkCount(
    count: Int?,
    name: String,
): Int =
    count?.takeIf { it in 1..HIGHEST_COUNT } ?: throw InvalidInputException("$name must be from 1 to $HIGHEST_COUNT")

/** What was sent isn't in the message, as it may be anything. */
private fun checkForm(
    text: String?,
    name: String,
    form: Regex,
    longest: Int,
): String =
    text?.takeIf { it.length <= longest && form.matches(it) }
        ?: throw InvalidInputException("$name is missing, or doesn't have the form of one")
