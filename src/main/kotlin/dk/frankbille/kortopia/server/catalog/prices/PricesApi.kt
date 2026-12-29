package dk.frankbille.kortopia.server.catalog.prices

import dk.frankbille.kortopia.server.catalog.CardIds
import dk.frankbille.kortopia.server.catalog.array
import dk.frankbille.kortopia.server.catalog.asked
import dk.frankbille.kortopia.server.catalog.day
import dk.frankbille.kortopia.server.catalog.id
import dk.frankbille.kortopia.server.catalog.inLanguages
import dk.frankbille.kortopia.server.catalog.writeText
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.web.invalid
import dk.frankbille.kortopia.server.web.notFound
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.ObjectMapper
import java.sql.ResultSet
import java.time.Clock
import java.time.LocalDate

data class Price(
    val card: String, val version: String, val source: String, val currency: String, val day: String, val market: Long?, val low: Long?,
)

data class Source(val source: String, val currency: String, val day: String)

data class Point(val day: String, val market: Long?, val low: Long?)

data class Series(val version: String, val source: String, val currency: String, val points: List<Point>)

data class PriceHistory(val card: String, val series: List<Series>)

fun ResultSet.amount(column: Int): Long? = getLong(column).takeUnless { wasNull() }

fun dayText(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).toString()

private const val COLUMNS = "s.card_id, s.version, s.source, s.currency, s.day, s.market, s.low"

private fun price(rs: ResultSet) = Price(
    rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), dayText(rs.getLong(5)), rs.amount(6), rs.amount(7),
)

@RestController
@RequestMapping("/api/v1")
class PricesApi(
    private val db: Database,
    private val feeds: FeedService,
    private val cursors: CursorService,
    private val json: ObjectMapper,
    private val clock: Clock,
) {
    @GetMapping("/changes/prices")
    fun changes(
        @RequestParam cursor: String?,
        @RequestParam language: List<String>?,
        @RequestParam limit: Int?,
        response: HttpServletResponse,
    ) {
        val asked = asked("prices", language, limit)
        val head = feeds.findLastRevision(FeedName.PRICES)
        val from = cursors.read(asked.scope, cursor, head)
        // The key is the number of the series.
        val after = if (from.key.isEmpty()) 0 else from.key.toLongOrNull() ?: throw invalid("The cursor isn't one from this server")

        val (inLanguages, languageArgs) = db.inLanguages(asked.languages)
        val args = listOf<Any>(from.revision, head, from.revision, after) + languageArgs + (asked.limit + 1)
        val rows = db.jdbc.query(
            "SELECT $COLUMNS, s.rev, s.id FROM price_series s WHERE rev >= ? AND rev <= ? AND (rev > ? OR id > ?)$inLanguages " +
                "ORDER BY rev, id LIMIT ?",
            { rs, _ -> price(rs) to Position(rs.getLong(8), rs.getLong(9).toString()) },
            *args.toTypedArray(),
        )
        val page = rows.take(asked.limit)
        val more = rows.size > page.size
        val next = if (more) page.last().second else Position.after(head)
        val sources = db.jdbc.query("SELECT source, currency, day FROM price_source ORDER BY source, currency") { rs, _ ->
            Source(rs.getString(1), rs.getString(2), dayText(rs.getLong(3)))
        }

        response.writeText { out ->
            out.write("{\"cursor\":${json.writeValueAsString(cursors.write(asked.scope, next))},\"more\":$more,")
            out.write("\"sources\":${json.writeValueAsString(sources)},\"prices\":")
            out.array(page.asSequence().map { json.writeValueAsString(it.first) }.asIterable())
            out.write("}")
        }
    }

    @PostMapping("/prices/lookup")
    fun lookUp(@RequestBody body: CardIds, response: HttpServletResponse) =
        latest(response, "c.id ${db.among}", db.list(body.checked()))

    @GetMapping("/sets/{language}/{set}/prices")
    fun ofSet(@PathVariable language: String, @PathVariable set: String, response: HttpServletResponse) {
        val id = id(language, set, "set")
        if (db.jdbc.query("SELECT 1 FROM card_set WHERE id = ? AND removed = FALSE", { _, _ -> true }, id).isEmpty()) {
            throw notFound("There is no such set")
        }
        latest(response, "c.set_id = ?", id)
    }

    @GetMapping("/cards/{language}/{card}/prices")
    fun ofCard(@PathVariable language: String, @PathVariable card: String, response: HttpServletResponse) =
        latest(response, "c.id = ?", existing(language, card))

    private fun latest(response: HttpServletResponse, condition: String, argument: String) {
        val prices = db.jdbc.query(
            "SELECT $COLUMNS FROM card c JOIN price_series s ON s.card_id = c.id WHERE $condition AND c.removed = FALSE " +
                "ORDER BY s.card_id, s.version, s.source, s.currency",
            { rs, _ -> price(rs) },
            argument,
        )
        response.writeText { out ->
            out.write("{\"prices\":")
            out.array(prices.map(json::writeValueAsString))
            out.write("}")
        }
    }

    @GetMapping("/cards/{language}/{card}/prices/history")
    fun history(
        @PathVariable language: String,
        @PathVariable card: String,
        @RequestParam from: String?,
        @RequestParam to: String?,
    ): PriceHistory {
        fun parse(text: String) = day(text) ?: throw invalid("A day is such as 2026-12-28")
        val first = from?.let(::parse) ?: LocalDate.now(clock).minusYears(1)
        val last = to?.let(::parse)
        if (last != null && first > last) throw invalid("'from' is after 'to'")
        val id = existing(language, card)

        val series = LinkedHashMap<Triple<String, String, String>, MutableList<Point>>()
        db.jdbc.query(
            "SELECT s.version, s.source, s.currency, p.day, p.market, p.low FROM price_series s JOIN price_point p ON p.series_id = s.id " +
                "WHERE s.card_id = ? AND p.day >= ? AND p.day <= ? ORDER BY s.version, s.source, s.currency, p.day",
            { rs ->
                series.getOrPut(Triple(rs.getString(1), rs.getString(2), rs.getString(3))) { ArrayList() }
                    .add(Point(dayText(rs.getLong(4)), rs.amount(5), rs.amount(6)))
            },
            id, first.toEpochDay(), last?.toEpochDay() ?: Int.MAX_VALUE.toLong(),
        )
        return PriceHistory(id, series.map { (key, points) -> Series(key.first, key.second, key.third, points) })
    }

    private fun existing(language: String, card: String): String {
        val id = id(language, card, "card")
        if (db.jdbc.query("SELECT 1 FROM card WHERE id = ? AND removed = FALSE", { _, _ -> true }, id).isEmpty()) {
            throw notFound("There is no such card")
        }
        return id
    }
}
