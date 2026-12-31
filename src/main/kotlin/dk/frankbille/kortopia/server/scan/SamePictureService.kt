package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.card.CardCorrectionService
import dk.frankbille.kortopia.server.fingerprint.FingerprintMethod
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Artwork this alike is the same. */
private const val SAME_ARTWORK = 0.90f

/** Less is needed of two cards with the same name, which are likely to be printed again. */
private const val SAME_ARTWORK_AND_NAME = 0.80f

/** And less still when both are marked as printed again. */
private const val SAME_REPRINT = 0.65f

/** A fingerprint has the artwork first, and then the whole card. */
private const val PARTS = 2

/**
 * Which cards look the same, so that only the number tells them apart. When a scanner takes one for the other, it did see
 * the right picture.
 *
 * It is the scanner's own rule: `sharingArtwork` in `CardIndex.swift` in the app, with the same limits. The server
 * has the same fingerprints, and what else it goes by is on the cards. When it changes there, change it here.
 */
@Service
class SamePictureService(
    private val scannedCardRepository: ScannedCardRepository,
    private val cardCorrectionService: CardCorrectionService,
    private val json: ObjectMapper,
) {

    /** Those of [pairs] that look the same. A card without fingerprints only does by its file, or its name and number. */
    fun findSame(pairs: Set<CardPair>): Set<CardPair> {
        if (pairs.isEmpty()) {
            return emptySet()
        }
        val ids = pairs.flatMap { listOf(it.firstId, it.secondId) }.distinct().toTypedArray()
        val corrections = cardCorrectionService.findFor(ids)
        val cards =
            scannedCardRepository
                .findCards(ids)
                .associate { card ->
                    val body = cardCorrectionService.effectiveBody(card.id, card.body, corrections)
                    card.id to Look(card, json.readTree(body))
                }
        val prints =
            scannedCardRepository
                .findPrints(FingerprintMethod.NEWEST.id, ids)
                .associate { it.cardId to readArtworks(it.content) }
        return pairs
            .filter { pair ->
                val first = cards[pair.firstId]
                val second = cards[pair.secondId]
                first != null &&
                    second != null &&
                    looksSame(first, second, prints[pair.firstId].orEmpty(), prints[pair.secondId].orEmpty())
            }.toSet()
    }

    private fun looksSame(
        card: Look,
        other: Look,
        prints: List<FloatArray>,
        otherPrints: List<FloatArray>,
    ): Boolean {
        val isSameName = card.name.isNotEmpty() && card.name == other.name
        val isSameNumber = card.printed != null && card.printed == other.printed
        if ((isSameName && isSameNumber) || card.hasSameFileAs(other)) {
            return true
        }
        val isDrawnByTwo =
            card.illustrator != null && other.illustrator != null && card.illustrator != other.illustrator
        val needed =
            when {
                !isSameName || isDrawnByTwo -> SAME_ARTWORK
                card.isReprinted && other.isReprinted -> SAME_REPRINT
                else -> SAME_ARTWORK_AND_NAME
            }
        return prints.any { print -> otherPrints.any { compare(print, it) >= needed } }
    }

    /** The first half of each fingerprint, in half precision. */
    private fun readArtworks(content: ByteArray): List<FloatArray> {
        val size = FingerprintMethod.NEWEST.bytes
        return (0 until content.size / size).map { index ->
            val numbers =
                ByteBuffer
                    .wrap(
                        content,
                        index * size,
                        size / PARTS,
                    ).order(ByteOrder.LITTLE_ENDIAN)
                    .asShortBuffer()
            FloatArray(numbers.remaining()) { java.lang.Float.float16ToFloat(numbers.get(it)) }
        }
    }

    /** Both have the length 1, so this is 1 for the same picture. */
    private fun compare(
        print: FloatArray,
        other: FloatArray,
    ): Float {
        var sum = 0f
        for (index in print.indices) {
            sum += print[index] * other[index]
        }
        return sum
    }

    private class Look(
        val card: ScannedCard,
        body: JsonNode,
    ) {

        val name = lettersOf(body.findText("name").orEmpty())
        val printed = body.findText("printed")
        val illustrator = body.findText("illustrator")?.let(::lettersOf)
        val isReprinted = body.get("reprinted")?.asBoolean() ?: false

        fun hasSameFileAs(other: Look): Boolean =
            (card.largeImage != null && card.largeImage == other.card.largeImage) ||
                (card.smallImage != null && card.smallImage == other.card.smallImage)

        private fun JsonNode.findText(field: String): String? = get(field)?.asString()

        /** Without punctuation and capitals, to compare. */
        private fun lettersOf(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }
    }
}
