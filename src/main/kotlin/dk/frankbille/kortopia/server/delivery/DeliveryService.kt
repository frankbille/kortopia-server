package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.synckey.Deliverer
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import tools.jackson.databind.node.ObjectNode
import java.time.Clock

private const val LINES_IN_A_CHUNK = 1000

/** What deliveries of sets, cards, prices and pictures share. */
@Service
class DeliveryService(
    private val feedService: FeedService,
    private val deliveryRecordService: DeliveryRecordService,
    private val lastDeliveryRepository: LastDeliveryRepository,
    private val clock: Clock,
) {

    /**
     * Everything about one delivery goes in [work], also checking what is in its address: then it is remembered whatever
     * becomes of it.
     */
    fun receive(
        kind: DeliveryKind,
        deliverer: Deliverer,
        work: (IncomingDelivery) -> DeliveryResult,
    ): DeliveryResult {
        val delivery = IncomingDelivery(kind, deliverer)
        val result =
            try {
                work(delivery)
            } catch (failure: Exception) {
                if (!delivery.isSaved) {
                    deliveryRecordService.recordFailure(delivery, failure)
                }
                throw failure
            }
        if (!result.isSaved) {
            deliveryRecordService.recordNotSaved(delivery, result)
        }
        return result
    }

    /** A delivery with an item on each line. */
    fun <T : Any> saveLines(
        delivery: IncomingDelivery,
        content: DeliveredContent,
        rules: DeliveryRules,
        handler: LineHandler<T>,
    ): DeliveryResult =
        DeliveryFile.receive(content).use { file ->
            file.readLines { lines ->
                save(delivery, handler.feedName, rules) { change, tally ->
                    val seenKeys = HashSet<String>()
                    for (chunk in lines.chunked(LINES_IN_A_CHUNK)) {
                        tally.lineCount += chunk.size
                        val goodLines = chunk.mapNotNull { readLine(it, handler, seenKeys, tally) }
                        if (goodLines.isNotEmpty()) {
                            handler.save(goodLines, change, tally)
                        }
                        tally.endChunk()
                    }
                    handler.finish()
                }
            }
        }

    /** All of [work] is saved, or nothing of it. */
    fun save(
        delivery: IncomingDelivery,
        feedName: FeedName,
        rules: DeliveryRules,
        work: (Change, DeliveryTally) -> Unit,
    ): DeliveryResult {
        val tally = DeliveryTally()
        val result =
            try {
                feedService.write(feedName) { change ->
                    work(change, tally)
                    finish(delivery, rules, tally)
                }
            } catch (exception: NotSavedException) {
                tally.toResult(exception.objection)
            }
        delivery.isSaved = result.isSaved
        log.info(
            "Delivery to {}: saved {}, added {}, changed {}, unchanged {}, removed {}, refused {}",
            feedName,
            result.isSaved,
            result.added,
            result.changed,
            result.unchanged,
            result.removed,
            result.refusedCount,
        )
        return result
    }

    private fun finish(
        delivery: IncomingDelivery,
        rules: DeliveryRules,
        tally: DeliveryTally,
    ): DeliveryResult {
        tally.endChunk()
        tally.findObjection(rules)?.let { throw NotSavedException(it) }
        // Also when nothing was new: it says that the program that delivers is still at it.
        if (tally.lineCount > 0) {
            lastDeliveryRepository.saveTime(delivery.kind.id, clock.millis())
        }
        val result = tally.toResult()
        deliveryRecordService.recordSaved(delivery, result)
        return result
    }

    private fun <T : Any> readLine(
        line: DeliveryLine,
        handler: LineHandler<T>,
        seenKeys: MutableSet<String>,
        tally: DeliveryTally,
    ): ReadLine<T>? {
        var itemId: String? = null
        try {
            val json = readJson(line)
            itemId = handler.findItemId(json)
            val item = handler.read(json)
            if (!seenKeys.add(handler.getUniqueKey(item))) {
                throw LineRefusedException(LineErrorCode.DUPLICATE, "This is in the delivery already")
            }
            return ReadLine(line.number, itemId.orEmpty(), item)
        } catch (refusal: LineRefusedException) {
            tally.refuse(RefusedLine(line.number, itemId, refusal.errorCode, refusal.detail))
            return null
        }
    }

    private fun readJson(line: DeliveryLine): ObjectNode {
        if (line.isTooLong) {
            throw LineRefusedException(LineErrorCode.TOO_LONG, "A line may be at most 256 KB")
        }
        val text = line.text ?: throw LineRefusedException(LineErrorCode.INVALID, "The line isn't UTF-8")
        return StrictJson.readObject(text)
            ?: throw LineRefusedException(LineErrorCode.INVALID, "The line isn't a JSON object")
    }

    private companion object {

        val log = LoggerFactory.getLogger(DeliveryService::class.java)!!
    }
}

/** Undoes everything the delivery has written so far. */
private class NotSavedException(
    val objection: DeliveryObjection,
) : RuntimeException(null, null, false, false)
