package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.catalog.prices.PriceDays
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import jakarta.servlet.http.HttpServletRequest
import java.time.Clock
import java.time.LocalDate
import java.util.TreeMap
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode

data class SetLine(
    val id: String? = null,
    val language: String? = null,
    val name: String? = null,
    val names: Map<String, String?>? = null,
    val series: String? = null,
    val code: String? = null,
    val releaseDate: String? = null,
    val official: Long? = null,
    val removed: Boolean? = null,
)

data class ReferenceLine(val source: String? = null, val id: String? = null, val version: String? = null)

data class CardLine(
    val id: String? = null,
    val set: String? = null,
    val name: String? = null,
    val names: Map<String, String?>? = null,
    val number: String? = null,
    val printed: String? = null,
    val position: Long? = null,
    val versions: List<String?>? = null,
    val illustrator: String? = null,
    val rarity: String? = null,
    val category: String? = null,
    val reprinted: Boolean? = null,
    val stamped: Boolean? = null,
    val references: List<ReferenceLine?>? = null,
    val extra: JsonNode? = null,
    val removed: Boolean? = null,
)

/** As stored in `card_set.body`: what the app gets. */
private data class SetBody(
    val id: String, val language: String, val name: String, val names: Map<String, String>?, val series: String?, val code: String?,
    val releaseDate: String?, val official: Long?,
)

/** As stored in `card.body`: what the app gets, but for the pictures. */
private data class CardBody(
    val id: String, val set: String, val name: String, val names: Map<String, String>?, val number: String, val printed: String?,
    val versions: List<String>, val illustrator: String?, val rarity: String?, val category: String?, val reprinted: Boolean, val stamped: Boolean,
)

/** As stored in `card.details`. */
private data class Details(val references: List<ReferenceLine>?, val extra: JsonNode?)

/** A checked line. Without [body] it says that the set is removed. */
class NewSet(val id: String, val body: String?)

class NewCard(val id: String, val content: Content?) {
    data class Content(val set: String, val position: Int, val body: String, val details: String)
}

private val DAY = Regex("\\d{4}-\\d{2}-\\d{2}")

/** A day written as `2026-12-28`, or null. */
fun day(text: String): LocalDate? = if (DAY.matches(text)) runCatching { LocalDate.parse(text) }.getOrNull() else null

/** Text that the database keeps as it is: a lone half of a character would be stored as something else. */
private fun whole(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val point = text.codePointAt(i)
        if (point in 0xD800..0xDFFF) return false
        i += Character.charCount(point)
    }
    return true
}

/** [value] if it is at most [max] characters, and at least [min]. An optional field that is empty is the same as left out. */
private fun checked(field: String, value: String?, max: Int, min: Int = 0): String? {
    if (value == null) return null
    refuseUnless(value.codePointCount(0, value.length) in min..max && whole(value)) {
        if (min > 0) "'$field' must have from $min to $max characters" else "'$field' may have at most $max characters"
    }
    return value
}

private fun optional(field: String, value: String?, max: Int): String? = checked(field, value, max)?.ifEmpty { null }

/** A version is part of a price's key, so it can't have characters that a database refuses. */
fun checkedVersion(value: String): String {
    refuseUnless(value.codePointCount(0, value.length) <= 100 && whole(value) && value.none { it.isISOControl() }) {
        "A version may have at most 100 characters"
    }
    return value
}

private fun otherNames(names: Map<String, String?>?): Map<String, String>? {
    if (names.isNullOrEmpty()) return null
    refuseUnless(names.size <= 30) { "'names' may have at most 30 names" }
    return TreeMap<String, String>().apply {
        for ((language, name) in names) {
            refuseUnless(name != null && whole(language)) { "'names' has a name that isn't text" }
            put(language, checked("names", name, 200)!!)
        }
    }
}

fun checkedId(id: String?): String {
    refuseUnless(id != null && isId(id)) { "An id is a language, a slash and the source's id, without spaces" }
    return id!!
}

/** Reads the lines of sets and cards, and writes what differs from what is there. */
@Component
class SetsAndCards(
    private val db: Database,
    private val deliveries: Deliveries,
    private val json: ObjectMapper,
    private val clock: Clock,
    private val index: CardIndex,
    private val priceDays: PriceDays,
) {
    fun deliverSets(request: HttpServletRequest, arriving: Arriving, strict: Boolean, allowRemovals: Int): Delivery = deliveries.lines(
        request, arriving, FeedName.CARDS, strict, allowRemovals,
        id = { line -> line.text("id")?.takeIf(::isId) },
        parse = { line -> set(line.into(SetLine::class.java)).let { it.id to it } },
        apply = ::writeSets,
    )

    fun deliverCards(request: HttpServletRequest, arriving: Arriving, strict: Boolean, allowRemovals: Int): Delivery = deliveries.lines(
        request, arriving, FeedName.CARDS, strict, allowRemovals,
        id = { line -> line.text("id")?.takeIf(::isId) },
        parse = { line -> card(line.into(CardLine::class.java)).let { it.id to it } },
        apply = ::writeCards,
    ).also { if (it.saved) priceDays.wake() }

    private fun set(line: SetLine): NewSet {
        val id = checkedId(line.id)
        val language = id.substringBefore('/')
        refuseUnless(line.language == null || line.language == language) { "'language' isn't the one in the id" }
        val name = checked("name", line.name, 200, min = 1)
        val names = otherNames(line.names)
        val series = optional("series", line.series, 200)
        val code = optional("code", line.code, 20)
        val releaseDate = line.releaseDate?.also { refuseUnless(day(it) != null) { "'releaseDate' must be a day such as 2026-12-28" } }
        refuseUnless(line.official == null || line.official in 0..100_000) { "'official' must be from 0 to 100000" }
        if (line.removed == true) return NewSet(id, null)
        refuseUnless(name != null) { "'name' is missing" }
        return NewSet(id, json.writeValueAsString(SetBody(id, language, name!!, names, series, code, releaseDate, line.official)))
    }

    private fun card(line: CardLine): NewCard {
        val id = checkedId(line.id)
        val set = line.set?.let(::checkedId)
        val name = checked("name", line.name, 200, min = 1)
        val names = otherNames(line.names)
        val number = checked("number", line.number, 30)
        val printed = optional("printed", line.printed, 40)
        refuseUnless(line.position == null || line.position in 0..1_000_000) { "'position' must be from 0 to 1000000" }
        refuseUnless((line.versions?.size ?: 0) <= 100) { "'versions' may have at most 100" }
        val versions = line.versions.orEmpty().map { checkedVersion(it ?: throw Refuse("invalid", "A version must be text")) }
        val illustrator = optional("illustrator", line.illustrator, 200)
        val rarity = optional("rarity", line.rarity, 100)
        val category = optional("category", line.category, 100)
        val details = Details(references(line.references), extra(line.extra))
        if (line.removed == true) return NewCard(id, null)
        refuseUnless(set != null) { "'set' is missing" }
        refuseUnless(name != null) { "'name' is missing" }
        refuseUnless(number != null) { "'number' is missing" }
        val body = CardBody(
            id, set!!, name!!, names, number!!, printed, versions, illustrator, rarity, category, line.reprinted == true, line.stamped == true,
        )
        val position = line.position?.toInt() ?: 0
        return NewCard(id, NewCard.Content(set, position, json.writeValueAsString(body), json.writeValueAsString(details)))
    }

    private fun references(references: List<ReferenceLine?>?): List<ReferenceLine>? {
        if (references.isNullOrEmpty()) return null
        refuseUnless(references.size <= 200) { "'references' may have at most 200" }
        return references.map {
            refuseUnless(it?.source != null && it.id != null) { "A reference needs 'source' and 'id'" }
            checked("references.source", it!!.source, 40)
            checked("references.id", it.id, 100)
            it.version?.let(::checkedVersion)
            it
        }
    }

    private fun extra(extra: JsonNode?): JsonNode? {
        if (extra == null || extra.isNull) return null
        refuseUnless(extra is ObjectNode) { "'extra' must be an object" }
        if (extra.isEmpty) return null
        val sorted = sorted(extra)
        val text = json.writeValueAsString(sorted)
        refuseUnless(text.toByteArray().size <= 16 * 1024 && whole(text)) { "'extra' may be at most 16 KB" }
        return sorted
    }

    /** With the fields of all objects in order, so that the order they were sent in doesn't count as a change. */
    private fun sorted(node: JsonNode): JsonNode = when (node) {
        is ObjectNode -> json.createObjectNode().also { sorted ->
            node.properties().sortedBy { it.key }.forEach { sorted.set(it.key, sorted(it.value)) }
        }
        is ArrayNode -> json.createArrayNode().also { sorted -> node.forEach { sorted.add(sorted(it)) } }
        else -> node
    }

    private fun writeSets(change: Change, lines: List<Numbered<NewSet>>, tally: Tally) {
        class Row(val body: String, val removed: Boolean)

        val ids = db.list(lines.map { it.id })
        val rows = HashMap<String, Row>()
        db.jdbc.query("SELECT id, body, removed FROM card_set WHERE id ${db.among}", { rs ->
            rows[rs.getString(1)] = Row(rs.getString(2), rs.getBoolean(3))
        }, ids)
        val withCards = if (lines.none { it.value.body == null }) emptySet() else {
            db.jdbc.query("SELECT DISTINCT set_id FROM card WHERE set_id ${db.among} AND removed = FALSE", { rs, _ -> rs.getString(1) }, ids).toSet()
        }

        val now = clock.millis()
        val writes = ArrayList<Array<Any>>()
        val removals = ArrayList<Array<Any>>()
        for (line in lines) {
            val set = line.value
            val row = rows[set.id]
            if (set.body == null) {
                when {
                    row == null || row.removed -> tally.unchanged++
                    set.id in withCards -> tally.refuse(line.line, set.id, "set_has_cards", "The set still has cards")
                    else -> {
                        tally.removed++
                        removals.add(arrayOf(true, change.revision, now, set.id))
                    }
                }
            } else {
                when {
                    row == null -> tally.added++
                    row.removed || row.body != set.body -> tally.changed++
                    else -> {
                        tally.unchanged++
                        continue
                    }
                }
                writes.add(arrayOf(set.id, set.id.substringBefore('/'), set.body, false, change.revision, now))
            }
        }
        db.jdbc.batchUpdate(
            "INSERT INTO card_set (id, language, body, removed, rev, updated_at) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO UPDATE SET " +
                "language = excluded.language, body = excluded.body, removed = excluded.removed, rev = excluded.rev, updated_at = excluded.updated_at",
            writes,
        )
        db.jdbc.batchUpdate("UPDATE card_set SET removed = ?, rev = ?, updated_at = ? WHERE id = ?", removals)
    }

    private fun writeCards(change: Change, lines: List<Numbered<NewCard>>, tally: Tally) {
        class Row(val content: NewCard.Content, val removed: Boolean)

        val rows = HashMap<String, Row>()
        db.jdbc.query("SELECT id, set_id, position, body, details, removed FROM card WHERE id ${db.among}", { rs ->
            rows[rs.getString(1)] = Row(NewCard.Content(rs.getString(2), rs.getInt(3), rs.getString(4), rs.getString(5)), rs.getBoolean(6))
        }, db.list(lines.map { it.id }))
        val sets = db.jdbc.query(
            "SELECT id FROM card_set WHERE id ${db.among} AND removed = FALSE",
            { rs, _ -> rs.getString(1) },
            db.list(lines.mapNotNull { it.value.content?.set }.distinct()),
        ).toSet()

        val now = clock.millis()
        val writes = ArrayList<Array<Any>>()
        val removals = ArrayList<Array<Any>>()
        for (line in lines) {
            val card = line.value
            val row = rows[card.id]
            val content = card.content
            if (content == null) {
                if (row == null || row.removed) {
                    tally.unchanged++
                } else {
                    tally.removed++
                    removals.add(arrayOf(true, change.revision, now, card.id))
                }
                continue
            }
            val language = card.id.substringBefore('/')
            if (content.set !in sets || content.set.substringBefore('/') != language) {
                tally.refuse(line.line, card.id, "unknown_set", "There is no such set in the card's language")
                continue
            }
            when {
                row == null -> tally.added++
                row.removed || row.content != content -> tally.changed++
                else -> {
                    tally.unchanged++
                    continue
                }
            }
            writes.add(arrayOf(card.id, content.set, language, content.position, content.body, content.details, false, change.revision, now))
        }
        db.jdbc.batchUpdate(
            "INSERT INTO card (id, set_id, language, position, body, details, removed, rev, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (id) DO UPDATE SET set_id = excluded.set_id, position = excluded.position, body = excluded.body, " +
                "details = excluded.details, removed = excluded.removed, rev = excluded.rev, updated_at = excluded.updated_at",
            writes,
        )
        index.write(writes.associate { it[0] as String to it[4] as String })
        db.jdbc.batchUpdate("UPDATE card SET removed = ?, rev = ?, updated_at = ? WHERE id = ?", removals)
        priceDays.changed(removals.map { it[3] as String } + writes.map { it[0] as String }.filter { rows[it]?.removed == true })
    }
}
