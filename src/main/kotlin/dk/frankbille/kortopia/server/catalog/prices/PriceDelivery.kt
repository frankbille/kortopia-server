package dk.frankbille.kortopia.server.catalog.prices

import dk.frankbille.kortopia.server.catalog.Deliveries
import dk.frankbille.kortopia.server.catalog.Numbered
import dk.frankbille.kortopia.server.catalog.Tally
import dk.frankbille.kortopia.server.catalog.checkedId
import dk.frankbille.kortopia.server.catalog.checkedVersion
import dk.frankbille.kortopia.server.catalog.day
import dk.frankbille.kortopia.server.catalog.into
import dk.frankbille.kortopia.server.catalog.isId
import dk.frankbille.kortopia.server.catalog.refuseUnless
import dk.frankbille.kortopia.server.catalog.text
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.portfolio.Values
import dk.frankbille.kortopia.server.synckey.Deliverer
import dk.frankbille.kortopia.server.web.invalid
import jakarta.servlet.http.HttpServletRequest
import java.sql.Types
import java.time.Clock
import java.time.LocalDate
import org.springframework.jdbc.core.queryForObject
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class PriceLine(val card: String? = null, val version: String? = null, val market: Long? = null, val low: Long? = null)

private data class NewPrice(val card: String, val version: String, val amounts: Amounts)

private data class Amounts(val market: Long?, val low: Long?)

/** The latest price of a series, as in `price_series`. */
private data class Latest(
    val id: Long, val card: String, val version: String, val day: Long, val amounts: Amounts, val rev: Long,
)

private data class NewPoint(val series: Long, val amounts: Amounts)

/** What one delivery is about. */
private class Batch(val source: String, val currency: String, val day: Long, var nextId: Long) {
    var good = false

    /** With a price that is new or another. */
    val cards = HashSet<String>()

    /** The first day without prices until now, if this delivery is newer than all before it. */
    var newFrom: Long? = null
}

private val SERIES_TYPES = intArrayOf(
    Types.INTEGER, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.INTEGER, Types.INTEGER, Types.INTEGER,
    Types.BIGINT,
)
private val POINT_TYPES = intArrayOf(Types.INTEGER, Types.INTEGER, Types.INTEGER, Types.INTEGER)

@RestController
@RequestMapping("/api/v1/ingest")
class PriceDelivery(
    private val db: Database, private val deliveries: Deliveries, private val values: Values, private val days: PriceDays, private val clock: Clock,
) {
    @PostMapping("/prices")
    fun deliver(
        @RequestParam source: String,
        @RequestParam currency: String,
        @RequestParam day: String,
        @RequestParam(defaultValue = "false") strict: Boolean,
        @AuthenticationPrincipal me: Deliverer,
        request: HttpServletRequest,
    ) = deliveries.receive("prices", me) { arriving ->
        if (!source.matches(Regex("[a-z0-9-]{1,40}"))) throw invalid("'source' may have a-z, 0-9 and -")
        if (!currency.matches(Regex("[A-Z]{3}"))) throw invalid("'currency' is three letters, such as EUR")
        val date = day(day) ?: throw invalid("'day' must be a day such as 2026-12-28")
        // Tomorrow is allowed: it is that somewhere already.
        if (date > LocalDate.now(clock).plusDays(1)) throw invalid("'day' is in the future")
        arriving.about = "$source, $currency, $date"

        var batch: Batch? = null
        deliveries.lines(
            request, arriving, FeedName.PRICES, strict, 0,
            id = { line -> line.text("card")?.takeIf(::isId) },
            parse = { line ->
                val price = price(line.into(PriceLine::class.java))
                "${price.card}\u0000${price.version}" to price
            },
            apply = { change, lines, tally ->
                val current = batch ?: Batch(
                    source, currency, date.toEpochDay(),
                    // Safe inside the feed's lock, as nobody else can add a series meanwhile.
                    db.jdbc.queryForObject<Long>("SELECT COALESCE(MAX(id), 0) FROM price_series")!! + 1,
                ).also { batch = it }
                write(current, change, lines, tally)
            },
            last = {
                batch?.let {
                    if (it.good) newest(it)
                    if (it.cards.isNotEmpty()) days.changed(it.day)
                    revalue(it)
                }
            },
        ).also { delivery ->
            if (delivery.saved) {
                // Once more, now that everybody can see the prices: a card that was being added meanwhile wasn't in any portfolio before.
                batch?.let { db.write { revalue(it) } }
                values.wake()
                days.wake()
            }
        }
    }.answer()

    /** At the end, because a phone that sends its portfolio has to wait from here on until this is saved. */
    private fun revalue(batch: Batch) {
        val newFrom = batch.newFrom
        if (newFrom != null) values.newDay(newFrom) else if (batch.cards.isNotEmpty()) values.repriced(batch.cards, batch.day)
    }

    private fun price(line: PriceLine): NewPrice {
        val card = checkedId(line.card)
        refuseUnless(line.version != null) { "'version' is missing" }
        for (amount in listOf(line.market, line.low)) {
            refuseUnless(amount == null || amount in 0..2_000_000_000) { "An amount is from 0 to 2000000000, in hundredths" }
        }
        return NewPrice(card, checkedVersion(line.version!!), Amounts(line.market, line.low))
    }

    private fun newest(batch: Batch) {
        val before = db.jdbc.query(
            "SELECT day FROM price_source WHERE source = ? AND currency = ?", { rs, _ -> rs.getLong(1) }, batch.source, batch.currency,
        ).firstOrNull()
        if (before != null && before >= batch.day) return
        batch.newFrom = if (before == null) batch.day else before + 1
        db.jdbc.update(
            "INSERT INTO price_source (source, currency, day) VALUES (?, ?, ?) ON CONFLICT (source, currency) DO UPDATE SET day = excluded.day " +
                "WHERE excluded.day > price_source.day",
            batch.source, batch.currency, batch.day,
        )
    }

    private fun write(batch: Batch, change: Change, lines: List<Numbered<NewPrice>>, tally: Tally) {
        val cards = db.list(lines.map { it.value.card }.distinct())
        val known = db.jdbc.query("SELECT id FROM card WHERE id ${db.among} AND removed = FALSE", { rs, _ -> rs.getString(1) }, cards).toSet()
        val series = db.jdbc.query(
            "SELECT id, card_id, version, day, market, low, rev FROM price_series WHERE card_id ${db.among} AND source = ? AND currency = ?",
            { rs, _ ->
                Latest(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4), Amounts(rs.amount(5), rs.amount(6)), rs.getLong(7))
            },
            cards, batch.source, batch.currency,
        ).associateBy { it.card to it.version }
        val points = HashMap<Long, Amounts>()
        db.jdbc.query(
            "SELECT series_id, market, low FROM price_point WHERE series_id ${db.amongNumbers} AND day = ?",
            { rs -> points[rs.getLong(1)] = Amounts(rs.amount(2), rs.amount(3)) },
            db.list(series.values.map { it.id }), batch.day,
        )

        val latest = ArrayList<Latest>()
        val history = ArrayList<NewPoint>()
        for (line in lines) {
            val price = line.value
            if (price.card !in known) {
                tally.refuse(line.line, price.card, "unknown_card", "There is no such card")
                continue
            }
            batch.good = true
            val old = series[price.card to price.version]
            if (old == null) {
                val id = batch.nextId++
                latest.add(Latest(id, price.card, price.version, batch.day, price.amounts, change.revision))
                history.add(NewPoint(id, price.amounts))
                batch.cards.add(price.card)
                tally.added++
                continue
            }
            val point = points[old.id]
            if (point == price.amounts) {
                tally.unchanged++
            } else {
                if (point == null) tally.added++ else tally.changed++
                history.add(NewPoint(old.id, price.amounts))
                batch.cards.add(price.card)
            }
            // An older day only corrects the history. The phones only hear of an amount that is another, not of a new day.
            if (batch.day >= old.day) {
                if (price.amounts != old.amounts) {
                    latest.add(old.copy(day = batch.day, amounts = price.amounts, rev = change.revision))
                } else if (batch.day > old.day) {
                    latest.add(old.copy(day = batch.day))
                }
            }
        }

        // With the types, so that the driver needn't ask the database what kind of nothing an empty amount is.
        db.jdbc.batchUpdate(
            "INSERT INTO price_series (id, card_id, language, version, source, currency, day, market, low, rev) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO UPDATE SET " +
                "day = excluded.day, market = excluded.market, low = excluded.low, rev = excluded.rev",
            latest.map {
                arrayOf<Any?>(
                    it.id, it.card, it.card.substringBefore('/'), it.version, batch.source, batch.currency, it.day,
                    it.amounts.market, it.amounts.low, it.rev,
                )
            },
            SERIES_TYPES,
        )
        db.jdbc.batchUpdate(
            "INSERT INTO price_point (series_id, day, market, low) VALUES (?, ?, ?, ?) " +
                "ON CONFLICT (series_id, day) DO UPDATE SET market = excluded.market, low = excluded.low",
            history.map { arrayOf<Any?>(it.series, batch.day, it.amounts.market, it.amounts.low) },
            POINT_TYPES,
        )
    }
}
