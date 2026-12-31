package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.card.CardCorrectionService
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper

/** Says how each scan went, from what the scanner answered and what is known about it. */
@Service
class JudgementService(
    private val scannedCardRepository: ScannedCardRepository,
    private val samePictureService: SamePictureService,
    private val cardCorrectionService: CardCorrectionService,
    private val json: ObjectMapper,
) {

    /** In the same order. */
    fun judge(answers: List<AnswerToJudge>): List<Judgement> {
        val rightCardIds = answers.mapNotNull { it.truth.rightCardId }.distinct()
        val printedNumbers = findPrintedNumbers(rightCardIds)
        val mixedPairs = answers.mapNotNull(::findMixedPair).toSet()
        val samePairs = samePictureService.findSame(mixedPairs)
        return answers.map { judge(it, printedNumbers[it.truth.rightCardId], samePairs) }
    }

    private fun judge(
        toJudge: AnswerToJudge,
        printedNumber: String?,
        samePairs: Set<CardPair>,
    ): Judgement {
        val answer = toJudge.answer
        val truth = toJudge.truth
        val isSamePicture = findMixedPair(toJudge) in samePairs
        return Judgement(
            outcome =
                when (answer.kind) {
                    AnswerKind.ASKED -> {
                        ScanOutcome.ASKED
                    }

                    AnswerKind.GAVE_UP -> {
                        ScanOutcome.GAVE_UP
                    }

                    AnswerKind.CARD -> {
                        when {
                            truth.truth == Truth.UNKNOWN -> ScanOutcome.UNKNOWN

                            // Whichever word was used for it: the cards are what counts.
                            truth.rightCardId == answer.cardId -> ScanOutcome.RIGHT

                            isSamePicture -> ScanOutcome.SAME_PICTURE

                            else -> ScanOutcome.WRONG
                        }
                    }
                },
            rightPlace =
                truth.rightCardId?.let { rightCardId ->
                    answer.considered
                        .indexOfFirst { it.cardId == rightCardId }
                        .takeIf { it >= 0 }
                        ?.plus(1)
                },
            mixedCardId = findMixedCard(toJudge),
            isSamePicture = isSamePicture,
            numberReading =
                when {
                    answer.numbers.isEmpty() -> NumberReading.NONE
                    printedNumber == null -> NumberReading.READ
                    printedNumber in answer.numbers -> NumberReading.RIGHT
                    else -> NumberReading.OTHER
                },
        )
    }

    private fun findMixedPair(toJudge: AnswerToJudge): CardPair? =
        findMixedCard(toJudge)?.let { CardPair.of(it, toJudge.truth.rightCardId!!) }

    /** The card that the right one was mixed up with, when both are known. */
    private fun findMixedCard(toJudge: AnswerToJudge): String? {
        val rightCardId = toJudge.truth.rightCardId ?: return null
        val answer = toJudge.answer
        val others = (listOfNotNull(answer.cardId) + answer.offeredCardIds).filter { it != rightCardId }
        return answer.considered.firstOrNull { it.cardId in others }?.cardId ?: others.firstOrNull()
    }

    private fun findPrintedNumbers(cardIds: List<String>): Map<String, String?> =
        if (cardIds.isEmpty()) {
            emptyMap()
        } else {
            val ids = cardIds.toTypedArray()
            val corrections = cardCorrectionService.findFor(ids)
            scannedCardRepository
                .findCards(ids)
                .associate { card ->
                    val body = cardCorrectionService.effectiveBody(card.id, card.body, corrections)
                    card.id to json.readTree(body).get("printed")?.asString()
                }
        }
}
