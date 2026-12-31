package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.portfolio.copy.findUuid
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Duration

private const val MOST_AT_ONCE = 100

/** Reads what a phone sends, each scan by itself, so that a bad one doesn't stop the others. */
@Service
class ScanReadingService(
    private val scannedCardRepository: ScannedCardRepository,
    private val properties: KortopiaProperties,
    private val json: ObjectMapper,
    private val clock: Clock,
) {

    fun readScans(nodes: List<JsonNode?>): ReadScans<CheckedScan> {
        val now = clock.millis()
        val oldest = now - Duration.ofDays(properties.scanDays).toMillis()
        return read(
            nodes = nodes,
            idField = "id",
            check = { node ->
                val scan = checkScan(json.treeToValue(node, SentScanInput::class.java), now)
                if (scan.scannedAt < oldest) {
                    throw ScanTooOldException()
                }
                scan
            },
            findCardIds = { listOfNotNull(it.truth.rightCardId) + it.answer.cardIds },
        )
    }

    fun readReplays(nodes: List<JsonNode?>): ReadScans<CheckedReplay> =
        read(
            nodes = nodes,
            idField = "scan",
            check = { checkReplay(json.treeToValue(it, SentScanReplayInput::class.java)) },
            findCardIds = { it.answer.cardIds },
        )

    private fun <T> read(
        nodes: List<JsonNode?>,
        idField: String,
        check: (JsonNode) -> T,
        findCardIds: (T) -> List<String>,
    ): ReadScans<T> {
        if (nodes.size > MOST_AT_ONCE) {
            throw InvalidInputException("At most $MOST_AT_ONCE in one request")
        }
        val refused = mutableListOf<RefusedScan>()
        val checked = mutableListOf<Sent<T>>()
        for (node in nodes) {
            val id = findUuid(node?.get(idField)?.takeIf { it.isString }?.asString()).orEmpty()
            try {
                if (node == null || !node.isObject) {
                    throw InvalidInputException("It must be an object")
                }
                checked += Sent(id, check(node))
            } catch (exception: ErrorCodeException) {
                refused += refuse(id, exception)
            } catch (_: JacksonException) {
                refused += RefusedScan(id, ErrorCode.INVALID.code, "It doesn't follow the contract")
            }
        }
        val knownCardIds = findKnownCardIds(checked.flatMap { findCardIds(it.item) })
        val (known, unknown) = checked.partition { knownCardIds.containsAll(findCardIds(it.item)) }
        return ReadScans(
            items = known.map { it.item },
            refused = refused + unknown.map { refuse(it.id, UnknownCardException()) },
        )
    }

    private fun findKnownCardIds(cardIds: List<String>): Set<String> =
        if (cardIds.isEmpty()) {
            emptySet()
        } else {
            scannedCardRepository.findKnownIds(cardIds.distinct().toTypedArray())
        }

    private fun refuse(
        id: String,
        exception: ErrorCodeException,
    ) = RefusedScan(id, exception.errorCode.code, exception.detail)

    private class Sent<T>(
        val id: String,
        val item: T,
    )
}

/** An id could be a place for any text, so it is only taken when it is that of a card. */
class UnknownCardException :
    ErrorCodeException("The server doesn't have one of the cards", ErrorCode.UNKNOWN_CARD, HttpStatus.BAD_REQUEST)

class ScanTooOldException : ErrorCodeException("Scans aren't kept that long", ErrorCode.TOO_OLD, HttpStatus.BAD_REQUEST)
