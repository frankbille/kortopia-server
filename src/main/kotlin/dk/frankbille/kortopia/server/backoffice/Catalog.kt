package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.cardindex.CardIndexService
import dk.frankbille.kortopia.server.catalog.Wanted
import dk.frankbille.kortopia.server.validation.parseDay
import dk.frankbille.kortopia.server.catalog.amount
import dk.frankbille.kortopia.server.db.Database
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.time.LocalDate

/** A set as it is stored, without its cards. */
data class SetInfo(
    val id: String, val language: String, val name: String, val names: List<OtherName>, val series: String?, val code: String?, val released: String?,
    val official: Long?, val changed: Long, val removed: Boolean,
) {
    val address get() = PageAddresses.set(id)
    val releaseDay: LocalDate? get() = released?.let(::parseDay)
}

data class OtherName(val language: String, val name: String)

data class SetCounts(val set: SetInfo, val counts: CardCounts) {
    val group get() = CardGroup(set.name, set.address, set.code ?: set.id.substringAfter('/'), set.released, counts)
}

/** A price as it is now. [behind] is how many days older it is than the newest from the same source. */
data class PriceNow(val version: String, val source: String, val currency: String, val day: Long, val market: Long?, val low: Long?, val behind: Long) {
    /** What a card is worth, as in the app: what it usually costs, else the lowest offer. */
    val text: String? get() = (market ?: low)?.let { Format.amount(it, currency) }
    val stopped get() = behind >= STOPPED

    companion object {
        /** After this many days without a card in what a source sends, it no longer counts as having a price. A day that came in part doesn't matter. */
        const val STOPPED = 7
    }
}

/** What one version of a card costs, in each currency. Without [prices] nobody knows. */
data class VersionPrice(val version: String, val prices: List<PriceNow>) {
    val isPriceless get() = prices.all { it.text == null }
}

data class CardReference(val source: String, val id: String, val version: String?) {
    val text get() = "$source $id"
}

data class CardInfo(
    val id: String, val name: String, val number: String, val printed: String?, val versions: List<VersionPrice>, val picture: String?,
    val set: String, val setName: String, val references: List<CardReference>, val changed: Long, val removed: Boolean,
) {
    val address get() = PageAddresses.card(id)
    val setAddress get() = PageAddresses.set(set)
    val language get() = id.substringBefore('/')
}

data class PictureInfo(val size: String, val address: String, val kind: String, val bytes: Long, val width: Int, val height: Int, val made: Boolean, val changed: Long)

data class Fact(val what: String, val value: String)

/** Everything about one card. [extra] is what the server doesn't look at, as it was sent. */
data class CardDetails(val card: CardInfo, val set: SetInfo, val names: List<OtherName>, val facts: List<Fact>, val pictures: List<PictureInfo>, val extra: String?) {
    val shown: PictureInfo? get() = pictures.firstOrNull { it.size == "large" } ?: pictures.firstOrNull()
}

/** Which cards of a set are shown. The names are in the address. */
enum class Only(val key: String?) { ALL(null), NO_PICTURE("no-picture"), NO_PRICE("no-price") }

/** Part of a statement, with the arguments for its question marks. */
class Condition(val sql: String, vararg val arguments: Any)

/**
 * What the pages about cards ask the database. It only reads, without a transaction, and never goes through all of `price_point`: whether a card has a price is in
 * `price_series`, which has the latest of each. Counting is done each time, so it can't be wrong; what that costs is in docs/MEASUREMENTS.md.
 */
@Component
class Catalog(private val db: Database, private val json: ObjectMapper, private val index: CardIndexService) {
    private val jdbc = db.jdbc

    /** A moment after the start, when the printed sizes and the search may not have all cards yet. */
    val isPreparing get() = !index.isReady

    // Sets ------------------------------------------------------------------------------------------------------------

    /** All sets that aren't removed, or those of one language, with what there is of their cards. */
    fun sets(language: String? = null): List<SetCounts> {
        val sets = if (language == null) setsWhere("removed = FALSE") else setsWhere("removed = FALSE AND language = ?", language)
        val counts = if (language == null) counts(sets, EVERYTHING, EVERYTHING) else counts(sets, Condition("c.language = ?", language), Condition("s.language = ?", language))
        return sets.map { SetCounts(it, counts[it.id] ?: empty(it)) }
    }

    /** Also one that is removed. */
    fun set(id: String): SetCounts? = setsWhere("id = ?", id).firstOrNull()?.let {
        SetCounts(it, counts(listOf(it), Condition("c.set_id = ?", id), Condition("s.card_id IN (SELECT id FROM card WHERE set_id = ?)", id))[id] ?: empty(it))
    }

    private fun empty(set: SetInfo) = CardCounts(sets = 1, printed = set.official ?: 0)

    private fun setsWhere(where: String, vararg arguments: Any): List<SetInfo> =
        jdbc.query("SELECT id, language, body, updated_at, removed FROM card_set WHERE $where", { rs, _ ->
            val body = json.readTree(rs.getString(3))
            SetInfo(
                rs.getString(1), rs.getString(2), body.text("name").orEmpty(), names(body), body.text("series"), body.text("code"), body.text("releaseDate"),
                // 0 is how some say that nothing is printed.
                body.get("official")?.asLong()?.takeIf { it > 0 }, rs.getLong(4), rs.getBoolean(5),
            )
        }, *arguments)

    /**
     * By set, for those of [sets] that have cards. A set has more cards than its printed size when some have a higher number, and can still lack one below it. So it is the
     * numbers from 1 to the printed size that are looked for, each counted once. Where no card's number is a plain one, nothing can be compared.
     *
     * The printed sizes are given to the database, as it would have to read the JSON of a set for each card, and PostgreSQL refuses some of what may be in it.
     */
    private fun counts(sets: List<SetInfo>, cards: Condition, prices: Condition): Map<String, CardCounts> {
        val sizes = sets.associate { it.id to (it.official ?: 0) }
        return jdbc.query(
            """WITH t AS MATERIALIZED (${db.paired})
               SELECT c.set_id, COUNT(*), SUM(CASE WHEN $NO_PICTURE THEN 0 ELSE 1 END), COALESCE(SUM(p.has), 0), COUNT(p.has),
                      COUNT(DISTINCT CASE WHEN i.number >= 1 AND i.number <= t.number THEN i.number END), COUNT(i.number)
               FROM card c JOIN t ON t.id = c.set_id
               LEFT JOIN card_index i ON i.card_id = c.id LEFT JOIN ${priced(prices)} p ON p.card_id = c.id
               WHERE c.removed = FALSE AND ${cards.sql} GROUP BY c.set_id""",
            { rs, _ ->
                val comparable = rs.getLong(7) > 0
                rs.getString(1) to CardCounts(
                    1, rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5) - rs.getLong(4),
                    printed = if (comparable) sizes.getValue(rs.getString(1)) else 0, found = if (comparable) rs.getLong(6) else 0,
                )
            },
            db.pairs(sizes), *prices.arguments, *cards.arguments,
        ).toMap()
    }

    /**
     * Each card a source has said something about, with 1 in `has` if it has a price now, 0 if it had one before, and nothing if it never did.
     * Only for a price that is empty now does this look in the history, from its first day until there is an amount: normally that is the first row. It is written so
     * that PostgreSQL can't choose to read all of the history instead, as it may with EXISTS.
     */
    private fun priced(prices: Condition) =
        """(SELECT s.card_id, MAX(CASE WHEN s.market IS NOT NULL OR s.low IS NOT NULL THEN CASE WHEN s.day > n.day - ${PriceNow.STOPPED} THEN 1 ELSE 0 END
                   WHEN (SELECT h.day FROM price_point h WHERE h.series_id = s.id AND (h.market IS NOT NULL OR h.low IS NOT NULL) ORDER BY h.day LIMIT 1) IS NOT NULL THEN 0 END) AS has
            FROM price_series s JOIN price_source n ON n.source = s.source AND n.currency = s.currency WHERE ${prices.sql} GROUP BY s.card_id)"""

    /** The numbers from 1 to the printed size that no card has, such as `5` and `40–52`. */
    fun missingNumbers(set: SetCounts): List<String> {
        if (set.counts.printed == 0L || set.counts.found == set.counts.printed) return emptyList()
        val there = jdbc.query(
            "SELECT DISTINCT i.number FROM card c JOIN card_index i ON i.card_id = c.id WHERE c.set_id = ? AND c.removed = FALSE AND i.number >= 1 AND i.number <= ? ORDER BY 1",
            { rs, _ -> rs.getLong(1) }, set.set.id, set.counts.printed,
        )
        return (listOf(0L) + there + (set.counts.printed + 1)).zipWithNext().filter { (a, b) -> b - a > 1 }
            .map { (a, b) -> if (b - a == 2L) "${a + 1}" else "${a + 1}–${b - 1}" }
    }

    // Cards -----------------------------------------------------------------------------------------------------------

    fun ofSet(set: String, only: Only, limit: Int, offset: Long): List<CardInfo> {
        val condition = when (only) {
            Only.ALL -> "1 = 1"
            Only.NO_PICTURE -> NO_PICTURE
            Only.NO_PRICE -> "COALESCE(p.has, 0) = 0"
        }
        val prices = priced(Condition("s.card_id IN (SELECT id FROM card WHERE set_id = ?)"))
        return cards(
            ids("SELECT c.id FROM card c LEFT JOIN $prices p ON p.card_id = c.id WHERE c.set_id = ? AND c.removed = FALSE AND $condition ORDER BY c.position, c.id LIMIT ? OFFSET ?", set, set, limit, offset),
        )
    }

    fun countFound(wanted: Wanted, language: String?): Long {
        val (where, arguments) = found(wanted, language)
        return jdbc.queryForObject<Long>("SELECT COUNT(*) FROM card_index i WHERE $where", *arguments)!!
    }

    /** Those with exactly that name first, and removed ones last. */
    fun find(wanted: Wanted, language: String?, limit: Int, offset: Long): List<CardInfo> {
        val (where, arguments) = found(wanted, language)
        return cards(
            ids(
                """SELECT c.id FROM card_index i JOIN card c ON c.id = i.card_id WHERE $where
                   ORDER BY c.removed, CASE WHEN i.names LIKE ? ESCAPE '\' THEN 0 ELSE 1 END, c.language, c.set_id, c.position, c.id LIMIT ? OFFSET ?""",
                *arguments, wanted.exactly, limit, offset,
            ),
        )
    }

    private fun found(wanted: Wanted, language: String?): Pair<String, Array<Any>> =
        if (language == null) wanted.condition to wanted.arguments.toTypedArray()
        else "${wanted.condition} AND i.card_id LIKE ?" to (wanted.arguments + "$language/%").toTypedArray()

    /**
     * Cards that lack something, or are removed. What changed last comes first, so a new card is on top.
     *
     * @param prices the condition is about prices too, as `p`, and those that lost theirs come before all others
     */
    fun lacking(cards: Condition, prices: Boolean, limit: Int, offset: Long): List<CardInfo> = cards(
        ids(
            "SELECT c.id FROM ${from(prices)} WHERE ${cards.sql} ORDER BY ${if (prices) "CASE WHEN p.has = 0 THEN 0 ELSE 1 END, " else ""}c.updated_at DESC, c.id LIMIT ? OFFSET ?",
            *cards.arguments, limit, offset,
        ),
    )

    /** The same cards in the order of their ids, some at a time, so that a long list is never in memory. */
    fun eachLacking(cards: Condition, prices: Boolean, work: (CardInfo) -> Unit) {
        var after = ""
        do {
            val page = ids("SELECT c.id FROM ${from(prices)} WHERE ${cards.sql} AND c.id > ? ORDER BY c.id LIMIT 2000", *cards.arguments, after)
            cards(page).forEach(work)
            after = page.lastOrNull() ?: break
        } while (page.size == 2000)
    }

    private fun from(prices: Boolean) = if (prices) "card c LEFT JOIN ${priced(EVERYTHING)} p ON p.card_id = c.id" else "card c"

    fun countRemoved(): Map<String, Long> =
        jdbc.query("SELECT language, COUNT(*) FROM card WHERE removed = TRUE GROUP BY language") { rs, _ -> rs.getString(1) to rs.getLong(2) }.toMap()

    /** The last day each of these cards had a price. Only for a few cards: it looks in the history, though only at the end of it. */
    fun lastPriced(cards: List<CardInfo>): Map<String, Long> = jdbc.query(
        """SELECT card_id, MAX(day) FROM (SELECT s.card_id, (SELECT MAX(p.day) FROM price_point p WHERE p.series_id = s.id AND (p.market IS NOT NULL OR p.low IS NOT NULL)) AS day
           FROM price_series s WHERE s.card_id ${db.among}) last WHERE day IS NOT NULL GROUP BY card_id""",
        { rs, _ -> rs.getString(1) to rs.getLong(2) }, db.list(cards.map { it.id }),
    ).toMap()

    private fun ids(query: String, vararg arguments: Any): List<String> = jdbc.query(query, { rs, _ -> rs.getString(1) }, *arguments)

    /** In the order of [ids]. */
    private fun cards(ids: List<String>): List<CardInfo> {
        if (ids.isEmpty()) return emptyList()
        val prices = prices(ids)
        val found = jdbc.query(
            """SELECT c.id, c.set_id, c.body, c.small_image, c.large_image, c.updated_at, c.removed, c.details, s.body AS set_body
               FROM card c JOIN card_set s ON s.id = c.set_id WHERE c.id ${db.among}""",
            { rs, _ -> card(rs, prices[rs.getString(1)].orEmpty()) }, db.list(ids),
        ).associateBy { it.id }
        return ids.mapNotNull(found::get)
    }

    private fun card(rs: ResultSet, prices: List<PriceNow>): CardInfo {
        val id = rs.getString("id")
        val body = json.readTree(rs.getString("body"))
        // The versions the card has, and any other that has a price.
        val versions = (body.get("versions")?.values().orEmpty().map { it.asString() } + prices.map { it.version }).distinct()
        return CardInfo(
            id, body.text("name").orEmpty(), body.text("number").orEmpty(), body.text("printed"),
            versions.map { version -> VersionPrice(version, prices.filter { it.version == version }) },
            rs.getString("small_image")?.let { PageAddresses.picture(id, "small", it) } ?: rs.getString("large_image")?.let { PageAddresses.picture(id, "large", it) },
            rs.getString("set_id"), json.readTree(rs.getString("set_body")).text("name").orEmpty(), references(json.readTree(rs.getString("details"))),
            rs.getLong("updated_at"), rs.getBoolean("removed"),
        )
    }

    private fun prices(cards: List<String>): Map<String, List<PriceNow>> = jdbc.query(
        """SELECT s.card_id, s.version, s.source, s.currency, s.day, s.market, s.low, n.day - s.day
           FROM price_series s JOIN price_source n ON n.source = s.source AND n.currency = s.currency
           WHERE s.card_id ${db.among} ORDER BY s.card_id, s.version, s.source, s.currency""",
        { rs, _ ->
            rs.getString(1) to PriceNow(rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5), rs.amount(6), rs.amount(7), rs.getLong(8))
        },
        db.list(cards),
    ).groupBy({ it.first }, { it.second })

    /** Also one that is removed. */
    fun card(id: String): CardDetails? {
        val card = cards(listOf(id)).firstOrNull() ?: return null
        class Row(val body: JsonNode, val details: JsonNode, val position: Int)
        val row = jdbc.query(
            "SELECT body, details, position FROM card WHERE id = ?",
            { rs, _ -> Row(json.readTree(rs.getString(1)), json.readTree(rs.getString(2)), rs.getInt(3)) }, id,
        ).single()
        val facts = listOf(
            "Id" to id, "Number" to card.number, "On the card" to card.printed, "Order in the set" to Format.number(row.position.toLong()),
            "Rarity" to row.body.text("rarity"), "Category" to row.body.text("category"), "Illustrator" to row.body.text("illustrator"),
            "Another card has the same artwork" to yes(row.body, "reprinted"), "Has an anniversary stamp" to yes(row.body, "stamped"),
        ).mapNotNull { (what, value) -> value?.ifEmpty { null }?.let { Fact(what, it) } }
        val pictures = jdbc.query(
            "SELECT size, sha256, content_type, bytes, width, height, derived, updated_at FROM card_image WHERE card_id = ? ORDER BY size",
            { rs, _ ->
                PictureInfo(
                    rs.getString(1), PageAddresses.picture(id, rs.getString(1), rs.getString(2)), rs.getString(3).substringAfter('/').uppercase(), rs.getLong(4), rs.getInt(5),
                    rs.getInt(6), rs.getBoolean(7), rs.getLong(8),
                )
            },
            id,
        )
        val extra = row.details.get("extra")?.let { json.writerWithDefaultPrettyPrinter().writeValueAsString(it) }
        return CardDetails(card, setsWhere("id = ?", card.set).single(), names(row.body), facts, pictures, extra)
    }

    private fun yes(body: JsonNode, field: String) = if (body.get(field)?.asBoolean() == true) "Yes" else null

    private fun references(details: JsonNode): List<CardReference> = details.get("references")?.values().orEmpty().map {
        CardReference(it.text("source").orEmpty(), it.text("id").orEmpty(), it.text("version"))
    }

    private fun names(body: JsonNode) = body.get("names")?.properties().orEmpty().map { (language, name) -> OtherName(Format.language(language), name.asString()) }

    private fun JsonNode.text(field: String): String? = get(field)?.takeIf { it.isString }?.asString()

    companion object {
        /** For `card` as `c`. */
        const val NO_PICTURE = "c.small_image IS NULL AND c.large_image IS NULL"
        private val EVERYTHING = Condition("1 = 1")
    }
}
