package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.catalog.prices.amount
import dk.frankbille.kortopia.server.db.Database
import java.time.Instant
import java.time.ZoneId

/** A day of a portfolio, with the prices of one source. `PortfolioDay` in the contract says what the numbers are. */
data class ValueDay(
    val source: String, val currency: String, val day: Long, val value: Long, val copies: Int, val unpriced: Int, val olderPrice: Int,
    val fromPrices: Long?, val fromCards: Long?,
)

/** What a portfolio is worth with the latest prices of one source. [priced] copies have a price there. */
data class ValueNow(val source: String, val currency: String, val value: Long, val priced: Long)

/** Cardmarket makes its prices at night and dates them in this zone, so a day of a portfolio has to begin and end there too. */
val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

fun dayOf(time: Long): Long = Instant.ofEpochMilli(time).atZone(ZONE).toLocalDate().toEpochDay()

/**
 * What one copy is worth, or null without a price. The app has the same rule (`CardPrices.value`), and the two have to agree.
 * When it changes, all days have to be worked out again: see "The value of each day" in docs/ARCHITECTURE.md.
 */
@Suppress("UNUSED_PARAMETER") // The grade is for frankbille/kortopia#26.
private fun worth(market: Int?, low: Int?, grade: String): Int? = market ?: low

/** What the price depends on in a copy's condition: nothing yet. Copies with the same grade are the same to the price. */
@Suppress("UNUSED_PARAMETER")
private fun grade(condition: String): String = ""

/** Works out days from the copies and the prices. It only reads. */
class ValueCalculation(private val db: Database) {
    private val jdbc = db.jdbc

    /** Copies that are the same to the price: how many more or fewer there are from a day on. */
    private class Holding(val grade: String) {
        val changes = HashMap<Long, Int>()

        fun add(count: Int, day: Long) {
            changes.merge(day, count, Int::plus)
        }

    }

    /** How many there are of all of these at the end of each day. The first place is for [before] and everything earlier. */
    private fun counts(holdings: Iterable<Holding>, before: Long, size: Int): IntArray {
        val counts = IntArray(size)
        for (holding in holdings) {
            for ((day, count) in holding.changes) {
                val place = maxOf(0, day - before)
                if (place < size) counts[place.toInt()] += count
            }
        }
        for (i in 1 until size) counts[i] += counts[i - 1]
        return counts
    }

    private class Series(val id: Long, val source: Pair<String, String>, val holdings: List<Holding>)

    /** The numbers of one source. The first place is the day before the first one that was asked for. */
    private class Sums(size: Int) {
        val value = LongArray(size)
        val priced = IntArray(size)
        val older = IntArray(size)
        val fromPrices = LongArray(size)
    }

    /** The prices of one series, a place for each day. */
    private class Points(size: Int) {
        val market = IntArray(size)
        val low = IntArray(size)
        val there = BooleanArray(size)

        fun put(place: Int, market: Long?, low: Long?) {
            this.market[place] = market?.toInt() ?: NONE
            this.low[place] = low?.toInt() ?: NONE
            there[place] = true
        }
    }

    /** With the latest prices, as the app shows it: the last of [days] ends with the newest delivery, and what the user did since isn't in it. */
    fun now(user: String): List<ValueNow> {
        val now = LinkedHashMap<Pair<String, String>, ValueNow>()
        jdbc.query(
            """SELECT s.source, s.currency, s.market, s.low, c.condition, COUNT(*) FROM portfolio_copy c JOIN price_series s ON s.card_id = c.card_id AND s.version = c.version
               WHERE c.user_id = ? AND c.removed_at IS NULL GROUP BY s.source, s.currency, s.market, s.low, c.condition ORDER BY s.source, s.currency""",
            { rs ->
                val worth = worth(rs.amount(3)?.toInt(), rs.amount(4)?.toInt(), grade(rs.getString(5)))
                val copies = rs.getLong(6)
                val before = now.getOrPut(rs.getString(1) to rs.getString(2)) { ValueNow(rs.getString(1), rs.getString(2), 0, 0) }
                if (worth != null) now[before.source to before.currency] = before.copy(value = before.value + worth * copies, priced = before.priced + copies)
            },
            user,
        )
        return now.values.toList()
    }

    /** The days from [from] to the newest delivery of each source. The days before [from] must be right already. */
    fun days(user: String, from: Long): List<ValueDay> {
        val lastDays = HashMap<Pair<String, String>, Long>()
        jdbc.query("SELECT source, currency, day FROM price_source") { rs -> lastDays[rs.getString(1) to rs.getString(2)] = rs.getLong(3) }
        val last = lastDays.values.maxOrNull() ?: return emptyList()
        if (from > last) return emptyList()

        val holdings = holdings(user)
        val firstKnown = HashMap<Pair<String, String>, Long>()
        jdbc.query(
            "SELECT source, currency, MIN(day) FROM portfolio_value WHERE user_id = ? GROUP BY source, currency",
            { rs -> firstKnown[rs.getString(1) to rs.getString(2)] = rs.getLong(3) }, user,
        )
        val (series, firstPrice) = series(holdings)
        // A copy can have been added long before there were prices.
        val first = maxOf(from, listOfNotNull(firstPrice, firstKnown.values.minOrNull()).minOrNull() ?: return emptyList())
        if (first > last) return emptyList()

        val before = first - 1
        val size = (last - before + 1).toInt()
        val sums = HashMap<Pair<String, String>, Sums>()
        // As many at a time as fit in little memory, however many years it is.
        for (part in series.chunked((POINTS_AT_A_TIME / size).coerceIn(1, 1000))) {
            val points = points(part, before, size)
            for (one in part) add(one, points.getValue(one.id), before, sums.getOrPut(one.source) { Sums(size) })
        }

        val copies = counts(holdings.values.flatten(), before, size)

        return lastDays.flatMap { (source, lastDay) ->
            val known = firstKnown[source]
            val sum = sums[source] ?: if (known == null) return@flatMap emptyList() else Sums(size)
            // The days begin when a copy first had a price. One that has been given out stays, whatever became of it.
            val firstPriced = (1 until size).firstOrNull { sum.priced[it] > 0 }?.let { before + it }
            val begin = listOfNotNull(known, firstPriced).minOrNull() ?: return@flatMap emptyList()
            (maxOf(begin, first)..lastDay).map { day ->
                val i = (day - before).toInt()
                val fromPrices = sum.fromPrices[i].takeIf { day > begin }
                ValueDay(
                    source.first, source.second, day, sum.value[i], copies[i], copies[i] - sum.priced[i], sum.older[i],
                    fromPrices, fromPrices?.let { sum.value[i] - sum.value[i - 1] - it },
                )
            }
        }
    }

    private fun add(series: Series, points: Points, before: Long, sums: Sums) {
        for (holding in series.holdings) {
            val counts = counts(listOf(holding), before, sums.value.size)
            var yesterday: Int? = null
            for (i in counts.indices) {
                val worth = if (points.there[i]) {
                    worth(points.market[i].takeIf { it != NONE }, points.low[i].takeIf { it != NONE }, holding.grade)
                } else {
                    yesterday // nothing is made up: it is the last price there was
                }
                if (worth != null) {
                    sums.value[i] += counts[i].toLong() * worth
                    sums.priced[i] += counts[i]
                    if (!points.there[i]) sums.older[i] += counts[i]
                    // Only what became dearer or cheaper while it was there. Everything else comes from the cards.
                    if (i > 0 && yesterday != null) sums.fromPrices[i] += minOf(counts[i], counts[i - 1]).toLong() * (worth - yesterday)
                }
                yesterday = worth
            }
        }
    }

    /** By card and version. */
    private fun holdings(user: String): Map<Pair<String, String>, List<Holding>> {
        class Past(val until: Long, val version: String, val condition: String)

        val past = HashMap<String, MutableList<Past>>()
        jdbc.query(
            "SELECT copy_id, until_at, version, condition FROM portfolio_copy_past WHERE user_id = ? ORDER BY copy_id, until_at",
            { rs -> past.getOrPut(rs.getString(1)) { ArrayList() }.add(Past(dayOf(rs.getLong(2)), rs.getString(3), rs.getString(4))) }, user,
        )
        val holdings = HashMap<Pair<String, String>, HashMap<String, Holding>>()
        jdbc.query(
            "SELECT id, card_id, version, condition, added_at, removed_at FROM portfolio_copy WHERE user_id = ?",
            { rs ->
                val card = rs.getString(2)
                val gone = rs.amount(6)?.let(::dayOf) ?: Long.MAX_VALUE
                // From a day and until another. What only was so within a day, isn't so at the end of any.
                fun had(version: String, condition: String, from: Long, until: Long) {
                    if (from >= until) return
                    val holding = holdings.getOrPut(card to version) { HashMap() }.getOrPut(grade(condition)) { Holding(grade(condition)) }
                    holding.add(1, from)
                    if (until != Long.MAX_VALUE) holding.add(-1, until)
                }

                var since = dayOf(rs.getLong(5))
                for (was in past[rs.getString(1)].orEmpty()) {
                    had(was.version, was.condition, since, minOf(was.until, gone))
                    since = maxOf(since, was.until)
                }
                had(rs.getString(3), rs.getString(4), since, gone)
            },
            user,
        )
        return holdings.mapValues { it.value.values.toList() }
    }

    /** The prices there are for what is held, and the first day of any of them. */
    private fun series(holdings: Map<Pair<String, String>, List<Holding>>): Pair<List<Series>, Long?> {
        val series = ArrayList<Series>()
        var first: Long? = null
        for (cards in holdings.keys.map { it.first }.distinct().chunked(5000)) {
            jdbc.query(
                "SELECT s.id, s.card_id, s.version, s.source, s.currency, " +
                    "(SELECT p.day FROM price_point p WHERE p.series_id = s.id ORDER BY p.day LIMIT 1) " +
                    "FROM price_series s WHERE s.card_id ${db.among}",
                { rs ->
                    holdings[rs.getString(2) to rs.getString(3)]?.let { held ->
                        series += Series(rs.getLong(1), rs.getString(4) to rs.getString(5), held)
                        rs.amount(6)?.let { day -> first = minOf(first ?: day, day) }
                    }
                },
                db.list(cards),
            )
        }
        return series to first
    }

    private fun points(series: List<Series>, before: Long, size: Int): Map<Long, Points> {
        val points = series.associate { it.id to Points(size) }
        val ids = db.list(points.keys)
        // The price on the day before, which can be from any time before that.
        val latest = "FROM price_point p WHERE p.series_id = s.id AND p.day <= ? ORDER BY p.day DESC LIMIT 1"
        jdbc.query(
            "SELECT s.id, (SELECT p.market $latest), (SELECT p.low $latest) FROM price_series s WHERE s.id ${db.amongNumbers}",
            { rs -> points.getValue(rs.getLong(1)).put(0, rs.amount(2), rs.amount(3)) }, before, before, ids,
        )
        jdbc.query(
            "SELECT series_id, day, market, low FROM price_point WHERE series_id ${db.amongNumbers} AND day > ? AND day < ?",
            { rs -> points.getValue(rs.getLong(1)).put((rs.getLong(2) - before).toInt(), rs.amount(3), rs.amount(4)) }, ids, before, before + size,
        )
        return points
    }

    private companion object {
        const val POINTS_AT_A_TIME = 100_000
        const val NONE = -1
    }
}
