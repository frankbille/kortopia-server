package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.pricestatistics.PriceDayService
import dk.frankbille.kortopia.server.catalog.amount
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.portfolio.dayOf
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Component
import java.time.Clock

/** Where prices come from, and what they are in. Two of these are never added together. */
data class Origin(val source: String, val currency: String) {
    val key get() = "$source-$currency"
    val title get() = "$source, $currency"
}

/** The prices of a day in one language, or in several. What the columns are is written at `price_day` in the migration. */
data class DayTotals(
    val prices: Long = 0, val value: Long = 0, val before: Long? = null, val compared: Long = 0, val rose: Long = 0, val fell: Long = 0, val fromPrices: Long = 0,
) {
    val same get() = compared - rose - fell
    operator fun plus(other: DayTotals) = DayTotals(
        prices + other.prices, value + other.value, before ?: other.before, compared + other.compared, rose + other.rose, fell + other.fell, fromPrices + other.fromPrices,
    )
}

/** A language with far fewer prices on a day than it [usually] has. */
data class TooFew(val language: String, val prices: Long, val usually: Long) {
    /** `English 1,200 of about 32,000` */
    val text get() = "${Format.language(language)} ${if (prices == 0L) "none" else Format.number(prices)} of ${Format.about(usually)}"
}

data class PriceDay(val day: Long, val totals: DayTotals, val byLanguage: Map<String, DayTotals>, val tooFew: List<TooFew>) {
    val isMissing get() = totals.prices == 0L
    val isPart get() = !isMissing && tooFew.isNotEmpty()

    /** Then it says something about the prices, and not only about what came. */
    val isWhole get() = !isMissing && !isPart
}

/** Days one after the other with the same thing wrong. */
data class Trouble(val first: Long, val last: Long, val day: PriceDay) {
    val text get() = Format.days(first, last) + ": " + if (day.isMissing) "no prices" else "only a part, " + day.tooFew.joinToString(", ") { it.text }
}

/** How the value of all cards changed from the day [from]: [fromPrices] is by the cards that have a price on both days, and the rest is prices that came or went. */
data class Period(val title: String, val from: Long, val before: Long, val change: Long, val fromPrices: Long) {
    val fromCards get() = change - fromPrices
}

/** Every day from the first one with prices, also those without any. In [language], or in all of them. */
class PriceDaysOf(val origin: Origin, val language: String?, val languages: List<String>, val days: List<PriceDay>) {
    /** The last day with prices, and the last where they weren't only a part. */
    val newest: PriceDay? = days.lastOrNull { !it.isMissing }
    val newestWhole: PriceDay? = days.lastOrNull { it.isWhole }

    /** Newest first. */
    val troubles: List<Trouble> by lazy {
        val found = ArrayList<Trouble>()
        for (day in days.filterNot { it.isWhole }) {
            val last = found.lastOrNull()
            if (last != null && day.isMissing && last.day.isMissing && day.day == last.last + 1) found[found.size - 1] = last.copy(last = day.day)
            else found += Trouble(day.day, day.day, day)
        }
        found.asReversed()
    }

    /** The last whole day that is at least [ago] days before [day]. */
    fun wholeBefore(day: Long, ago: Long): PriceDay? = days.lastOrNull { it.isWhole && it.day <= day - ago }

    /** What the last whole day is compared with, by name. */
    val before: List<Pair<String, PriceDay>> by lazy {
        val now = newestWhole ?: return@lazy emptyList()
        val first = days.first { it.isWhole }
        listOf("The day before" to wholeBefore(now.day, 1), "A week" to wholeBefore(now.day, 7), "A month" to wholeBefore(now.day, 30), "A year" to wholeBefore(now.day, 365), "All days" to first)
            .mapNotNull { (title, day) -> day?.takeIf { it.day < now.day }?.let { title to it } }
    }
}

/** What the pages about prices read from `price_day`, which [PriceDayService] keeps. It is a few rows for each day, so all of it is read. */
@Component
class PriceTotals(private val db: Database, private val clock: Clock) {
    private val jdbc = db.jdbc

    fun origins(): List<Origin> = jdbc.query("SELECT source, currency FROM price_source ORDER BY source, currency") { rs, _ -> Origin(rs.getString(1), rs.getString(2)) }

    /**
     * The two days themselves are compared, by the cards that have a price on both. To add up the days between them would be faster and nearly the same, but where one of those is
     * only a part, what rose over it would seem to be prices that went and came.
     */
    fun periods(of: PriceDaysOf): List<Period> {
        val now = of.newestWhole ?: return emptyList()
        val fromPrices = jdbc.query(
            """SELECT b.day, SUM(COALESCE(p.market, p.low) - COALESCE(b.market, b.low)) FROM price_point p JOIN price_point b ON b.series_id = p.series_id
               JOIN price_series s ON s.id = p.series_id JOIN card c ON c.id = s.card_id
               WHERE p.day = ? AND b.day ${db.amongNumbers} AND s.source = ? AND s.currency = ? AND c.removed = FALSE ${if (of.language == null) "" else "AND s.language = ?"} GROUP BY b.day""",
            { rs, _ -> rs.getLong(1) to rs.getLong(2) },
            *listOfNotNull<Any>(now.day, db.list(of.before.map { it.second.day }.distinct()), of.origin.source, of.origin.currency, of.language).toTypedArray(),
        ).toMap()
        return of.before.map { (title, day) -> Period(title, day.day, day.totals.value, now.totals.value - day.totals.value, fromPrices[day.day] ?: 0) }
    }

    /** Of each source. */
    fun newestDays(): Map<Origin, Long> =
        jdbc.query("SELECT source, currency, day FROM price_source") { rs, _ -> Origin(rs.getString(1), rs.getString(2)) to rs.getLong(3) }.toMap()

    /** Days that aren't worked out yet, or whose prices have just become others. */
    fun left(): Long = jdbc.queryForObject<Long>("SELECT COUNT(*) FROM price_day_work WHERE todo = TRUE AND (done_at = 0 OR follow = TRUE)")!!

    fun of(origin: Origin, language: String? = null): PriceDaysOf {
        val rows = HashMap<Long, HashMap<String, DayTotals>>()
        jdbc.query(
            "SELECT day, language, prices, value, day_before, compared, rose, fell, from_prices FROM price_day WHERE source = ? AND currency = ?",
            { rs ->
                rows.getOrPut(rs.getLong(1)) { HashMap() }[rs.getString(2)] =
                    DayTotals(rs.getLong(3), rs.getLong(4), rs.amount(5), rs.getLong(6), rs.getLong(7), rs.getLong(8), rs.getLong(9))
            },
            origin.source, origin.currency,
        )
        // Yesterday's prices are the newest until today's have come.
        return PriceDaysOf(origin, language, rows.values.flatMap { it.keys }.distinct().sortedBy(Format::language), judge(rows, language, dayOf(clock.millis()) - 1))
    }

    /** What to say on the first page of the backoffice. */
    fun problems(): List<String> = origins().mapNotNull { origin ->
        of(origin).newest?.takeIf { it.isPart }?.let { "Only a part of the prices came from ${origin.source} (${origin.currency}) on ${Format.day(it.day)}: ${it.tooFew.joinToString(", ") { few -> few.text }}" }
    }

    companion object {
        /** A day is compared with this many days before it that had prices. */
        const val USUAL_DAYS = 14

        /** In percent of the usual number. */
        const val FEW = 80

        /**
         * Each language is looked at by itself, as one that is missing altogether can be a small part of all prices. What is usual is the middle one of the days before, so
         * one strange day changes nothing, and a change that lasts is the usual after a week. More than usual is never strange: that is how a new language begins.
         */
        fun judge(rows: Map<Long, Map<String, DayTotals>>, language: String?, until: Long): List<PriceDay> {
            val last = maxOf(rows.keys.maxOrNull() ?: return emptyList(), until)
            val languages = if (language == null) rows.values.flatMap { it.keys }.distinct().sortedBy(Format::language) else listOf(language)
            val before = ArrayDeque<Map<String, DayTotals>>()
            val first = rows.filterValues { row -> languages.any { it in row } }.keys.minOrNull() ?: return emptyList()
            return (rows.keys.min()..last).map { day ->
                val row = rows[day].orEmpty()
                val here = row.filterKeys { it in languages }
                val tooFew = if (before.isEmpty()) emptyList() else languages.mapNotNull { one ->
                    val usually = before.map { it[one]?.prices ?: 0 }.sorted()[before.size / 2]
                    val prices = here[one]?.prices ?: 0
                    if (prices * 100 < usually * FEW) TooFew(one, prices, usually) else null
                }
                if (row.isNotEmpty()) {
                    before.addLast(row)
                    if (before.size > USUAL_DAYS) before.removeFirst()
                }
                PriceDay(day, here.values.fold(DayTotals(), DayTotals::plus), here, tooFew)
            }.dropWhile { it.day < first }
        }
    }
}
