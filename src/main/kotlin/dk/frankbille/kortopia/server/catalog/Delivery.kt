package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.synckey.Deliverer
import dk.frankbille.kortopia.server.web.safeText
import jakarta.servlet.http.HttpServletRequest
import java.time.Clock
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import tools.jackson.core.StreamReadFeature
import tools.jackson.databind.DatabindException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.MapperFeature
import tools.jackson.databind.cfg.CoercionAction
import tools.jackson.databind.cfg.CoercionInputShape
import tools.jackson.databind.exc.UnrecognizedPropertyException
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import tools.jackson.databind.type.LogicalType
import tools.jackson.module.kotlin.kotlinModule

data class Refused(val line: Int, val id: String?, val code: String, val detail: String)

/** The answer to a delivery, `Delivery` in the contract. */
data class Delivery(
    val saved: Boolean,
    val code: String?,
    val added: Int,
    val changed: Int,
    val unchanged: Int,
    val removed: Int,
    val refusedCount: Int,
    val refused: List<Refused>,
) {
    fun answer(): ResponseEntity<Delivery> = ResponseEntity.status(if (saved) 200 else 422).body(this)
}

/** Why one line isn't taken in. [detail] is for people. */
class Refuse(val code: String, val detail: String) : RuntimeException(null, null, false, false)

fun refuseUnless(ok: Boolean, detail: () -> String) {
    if (!ok) throw Refuse("invalid", detail())
}

/** Counts what a delivery does. */
class Tally {
    /** All that were delivered, without blank lines. */
    var lines = 0
    var added = 0
    var changed = 0
    var unchanged = 0
    var removed = 0
    private var refusedCount = 0
    private val first = ArrayList<Refused>()
    private val pending = ArrayList<Refused>()

    fun refuse(line: Int, id: String?, code: String, detail: String) {
        refusedCount++
        pending.add(Refused(line, id, code, detail))
    }

    /** Lines of one chunk can be refused in any order. The list has the first ones. */
    fun endOfChunk() {
        pending.sortBy { it.line }
        first.addAll(pending.take(100 - first.size))
        pending.clear()
    }

    /** For what was refused before the delivery could be saved. Call it last. */
    fun moveRefusedTo(other: Tally) {
        other.refusedCount += refusedCount
        other.pending.addAll(pending)
    }

    /** Why nothing may be saved, or null. */
    fun objection(strict: Boolean, allowRemovals: Int): String? = when {
        strict && refusedCount > 0 -> "strict"
        refusedCount * 10L > lines -> "too_many_refused"
        removed > allowRemovals -> "too_many_removals"
        else -> null
    }

    fun delivery(code: String?) = Delivery(code == null, code, added, changed, unchanged, removed, refusedCount, first.toList())
}

private class NotSaved(val code: String) : RuntimeException(null, null, false, false)

/** A line of a delivery that could be read. */
class Numbered<T>(val line: Int, val id: String, val value: T)

/** What deliveries of sets, cards, prices and pictures share. */
@Component
class Deliveries(private val feeds: FeedService, private val db: Database, private val clock: Clock, private val remembered: DeliveryLog) {
    /** Everything about one delivery goes in [work], also checking what is in its address: then it is remembered whatever becomes of it. */
    fun receive(kind: String, by: Deliverer, work: (Arriving) -> Delivery): Delivery {
        val arriving = Arriving(kind, by)
        val delivery = try {
            work(arriving)
        } catch (failure: Exception) {
            if (!arriving.isSaved) remembered.failed(arriving, failure)
            throw failure
        }
        if (!delivery.saved) remembered.notSaved(arriving, delivery)
        return delivery
    }

    /**
     * All of [work] is saved, or nothing of it.
     */
    fun save(arriving: Arriving, feed: FeedName, strict: Boolean, allowRemovals: Int, work: (Change, Tally) -> Unit): Delivery {
        val tally = Tally()
        val delivery = try {
            feeds.write(feed) { change ->
                work(change, tally)
                tally.endOfChunk()
                tally.objection(strict, allowRemovals)?.let { throw NotSaved(it) }
                // Also when nothing was new: it says that the program that delivers is still at it.
                if (tally.lines > 0) arrived(arriving.kind)
                tally.delivery(null).also { remembered.saved(arriving, it) }
            }.also { arriving.isSaved = true }
        } catch (e: NotSaved) {
            tally.delivery(e.code)
        }
        log.info(
            "Delivery to {}: saved {}, added {}, changed {}, unchanged {}, removed {}, refused {}",
            feed, delivery.saved, delivery.added, delivery.changed, delivery.unchanged, delivery.removed, delivery.refusedCount,
        )
        return delivery
    }

    private fun arrived(kind: String) {
        db.jdbc.update("INSERT INTO last_delivery (kind, at) VALUES (?, ?) ON CONFLICT (kind) DO UPDATE SET at = excluded.at", kind, clock.millis())
    }

    /**
     * A delivery of NDJSON.
     *
     * @param id the id of a line, if it can be read, for the list of refused lines
     * @param parse checks a line, and gives what it says and what may only be there once in a delivery
     * @param apply writes a chunk of good lines, and counts them
     * @param last what is left to do when all lines are written, in the same transaction
     */
    fun <T : Any> lines(
        request: HttpServletRequest,
        arriving: Arriving,
        feed: FeedName,
        strict: Boolean,
        allowRemovals: Int,
        id: (ObjectNode) -> String?,
        parse: (ObjectNode) -> Pair<String, T>,
        apply: (Change, List<Numbered<T>>, Tally) -> Unit,
        last: () -> Unit = {},
    ): Delivery = Delivered.receive(request).use { delivered ->
        delivered.read { lines ->
            save(arriving, feed, strict, allowRemovals) { change, tally ->
                val seen = HashSet<String>()
                for (chunk in lines.chunked(CHUNK)) {
                    tally.lines += chunk.size
                    val good = chunk.mapNotNull { read(it, id, parse, seen, tally) }
                    if (good.isNotEmpty()) apply(change, good, tally)
                    tally.endOfChunk()
                }
                last()
            }
        }
    }

    private fun <T : Any> read(
        line: Line, id: (ObjectNode) -> String?, parse: (ObjectNode) -> Pair<String, T>, seen: MutableSet<String>, tally: Tally,
    ): Numbered<T>? {
        var readId: String? = null
        try {
            if (line.tooLong) throw Refuse("too_long", "A line may be at most 256 KB")
            val text = line.text ?: throw Refuse("invalid", "The line isn't UTF-8")
            val node = runCatching { strictJson.readTree(text) }.getOrNull() as? ObjectNode ?: throw Refuse("invalid", "The line isn't a JSON object")
            readId = id(node)
            val (key, value) = parse(node)
            if (!seen.add(key)) throw Refuse("duplicate", "This is in the delivery already")
            return Numbered(line.number, readId.orEmpty(), value)
        } catch (e: Refuse) {
            tally.refuse(line.number, readId, e.code, e.detail)
            return null
        }
    }

    companion object {
        const val CHUNK = 1000
        private val log = LoggerFactory.getLogger(Deliveries::class.java)!!
    }
}

/**
 * For what is delivered. Nothing is turned into something else on the way, as 12.5 into the amount 12, or the number 7 into a name.
 */
private val strictJson: JsonMapper = JsonMapper.builder()
    .addModule(kotlinModule())
    .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
    .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
    .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
    .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
    .withCoercionConfig(LogicalType.Textual) {
        it.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
            .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
            .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail)
    }
    .build()

/** The line as [T], refusing fields that aren't in it. */
fun <T : Any> ObjectNode.into(type: Class<T>): T = try {
    strictJson.treeToValue(this, type)
} catch (e: UnrecognizedPropertyException) {
    throw Refuse("invalid", "There is no field called '${safeText(e.propertyName, 40)}'")
} catch (e: DatabindException) {
    val field = e.path.firstOrNull()?.propertyName
    throw Refuse("invalid", if (field == null) "The line doesn't follow the contract" else "'$field' doesn't have the right kind of value")
}

/** The text of a field, if it is one. */
fun ObjectNode.text(field: String): String? = get(field)?.takeIf { it.isString }?.asString()
