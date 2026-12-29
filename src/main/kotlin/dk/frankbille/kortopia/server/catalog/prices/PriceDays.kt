package dk.frankbille.kortopia.server.catalog.prices

import dk.frankbille.kortopia.server.db.Database
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What there was of prices on each day, in `price_day` and `price_jump`: how many, what they add up to, and how they compare with the day before. Only the
 * backoffice uses it.
 *
 * Whoever changes prices [marks][changed] the day in the same transaction, and calls [wake] afterwards. The day is then worked out here from all its prices,
 * and never by adding to what was there. So it doesn't matter in which order days come, or how often. Neither a delivery nor the app waits for it.
 *
 * It can't stay wrong: [check] finds days that nobody marked, and has each day worked out again about once a day, whatever the reason was. So it is also right
 * after a restore, or after an older version has been running.
 */
@Component
class PriceDays(private val db: Database, private val clock: Clock) {
    private val jdbc = db.jdbc
    private val worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("price-days").daemon().factory())
    private val waiting = AtomicBoolean()

    // What has to be worked out ---------------------------------------------------------------------------------------

    /** The prices of [day] are others. In the transaction that writes them. */
    fun changed(day: Long) {
        jdbc.update("INSERT INTO price_day_work (day, todo, follow, marks, done_at) VALUES (?, TRUE, TRUE, 1, 0) $MARK, follow = TRUE", day)
    }

    /** These cards were removed or came back, so all days they have prices for are others. In the transaction that writes it. */
    fun changed(cards: Collection<String>) {
        if (cards.isEmpty()) return
        // In the order of the days, as everybody who takes several of them, so that two can't wait for each other.
        jdbc.update(
            """INSERT INTO price_day_work (day, todo, follow, marks, done_at) SELECT DISTINCT p.day, TRUE, TRUE, 1, 0
               FROM price_series s JOIN price_point p ON p.series_id = s.id WHERE s.card_id ${db.among} ORDER BY p.day $MARK, follow = TRUE""",
            db.list(cards),
        )
    }

    /** Finds the days nobody has marked, such as all of them the first time, and takes the oldest results once more: all of them in [rounds] times. */
    fun check(rounds: Int = 24) {
        // Jumps from one day to the next in the index.
        jdbc.update(
            """INSERT INTO price_day_work (day, todo, follow, marks, done_at)
               WITH RECURSIVE d(day) AS (
                   SELECT MIN(day) FROM price_point UNION ALL SELECT (SELECT MIN(p.day) FROM price_point p WHERE p.day > d.day) FROM d WHERE d.day IS NOT NULL
               ) SELECT day, TRUE, FALSE, 1, 0 FROM d WHERE day IS NOT NULL ORDER BY day ON CONFLICT (day) DO NOTHING""",
        )
        val days = jdbc.queryForObject<Long>("SELECT COUNT(*) FROM price_day_work")!!
        jdbc.update(
            "UPDATE price_day_work SET todo = TRUE, marks = marks + 1 WHERE day IN (SELECT day FROM price_day_work WHERE todo = FALSE ORDER BY done_at, day LIMIT ?)",
            (days + rounds - 1) / rounds,
        )
        wake()
    }

    // Working it out --------------------------------------------------------------------------------------------------

    /** Call it when the transaction is over. */
    fun wake() {
        if (!worker.isShutdown && waiting.compareAndSet(false, true)) {
            worker.execute {
                waiting.set(false)
                work()
            }
        }
    }

    @EventListener(ApplicationReadyEvent::class)
    fun begin() {
        if (!worker.isShutdown) {
            worker.execute {
                try {
                    check()
                } catch (e: Exception) {
                    log.error("Couldn't see which days of prices to work out", e) // tried again by Housekeeping
                }
            }
        }
    }

    @PreDestroy
    fun stop() {
        worker.shutdown()
        worker.awaitTermination(10, TimeUnit.SECONDS)
    }

    /** The first day first, so that the day before is always right. After each it rests for as long as it took, as the app is more important. */
    private fun work() {
        val began = System.nanoTime()
        val failed = HashSet<Long>()
        var done = 0
        while (!worker.isShutdown) {
            val start = System.nanoTime()
            val next = try {
                jdbc.query("SELECT day, marks FROM price_day_work WHERE todo = TRUE ORDER BY day LIMIT ?", { rs, _ -> rs.getLong(1) to rs.getLong(2) }, failed.size + 1)
            } catch (e: Exception) {
                return log.error("Couldn't see which days of prices to work out", e)
            }
            val (day, marks) = next.firstOrNull { it.first !in failed } ?: break
            try {
                workOut(day, marks)
                done++
            } catch (e: Exception) {
                log.error("A day of prices couldn't be worked out. It is tried again within an hour", e)
                failed += day
                if (failed.size > 2) return
            }
            Thread.sleep(((System.nanoTime() - start) / 1_000_000).coerceAtMost(1000))
        }
        if (done > 50) log.info("Worked out {} days of prices in {} seconds", done, (System.nanoTime() - began) / 1_000_000_000)
    }

    private class Totals(val source: String, val currency: String, val before: Long?, val numbers: List<Any>)

    private fun workOut(day: Long, marks: Long) {
        val sources = jdbc.query("SELECT source, currency FROM price_source ORDER BY source, currency") { rs, _ -> rs.getString(1) to rs.getString(2) }
        val totals = ArrayList<Totals>()
        val jumps = ArrayList<Array<Any?>>()
        for ((source, currency) in sources) {
            // All days before this one are right already, or are marked and will have this one done again.
            val before = jdbc.query("SELECT MAX(day) FROM price_day WHERE source = ? AND currency = ? AND day < ?", { rs, _ -> rs.amount(1) }, source, currency, day).single()
            totals += totals(source, currency, day, before)
            if (before != null) jumps += jumps(source, currency, day, before)
        }
        db.write {
            val (marksNow, follow) = jdbc.query(
                "UPDATE price_day_work SET marks = marks WHERE day = ? RETURNING marks, follow", { rs, _ -> rs.getLong(1) to rs.getBoolean(2) }, day,
            ).firstOrNull() ?: return@write
            // Something changed while it was worked out, and this may have some of it. The day is still marked, so it is done again.
            if (marksNow != marks) return@write
            val old = jdbc.query("SELECT source, currency, language, prices, value FROM price_day WHERE day = ?", { rs, _ -> (1..5).map { rs.getString(it) } }, day).toSet()
            val new = totals.map { listOf(it.source, it.currency) + it.numbers.take(3).map(Any::toString) }.toSet()
            save(day, totals, jumps)
            jdbc.update("UPDATE price_day_work SET todo = FALSE, follow = FALSE, done_at = ? WHERE day = ?", clock.millis(), day)
            if (follow || old != new) sources.flatMap { (source, currency) -> next(source, currency, day) }.distinct().sorted().forEach(::again)
        }
    }

    /** By language: the language, and then the columns of `price_day` from `prices`, but for the day before. */
    private fun totals(source: String, currency: String, day: Long, before: Long?): List<Totals> = jdbc.query(
        """SELECT s.language, COUNT(*), SUM(p.worth), COUNT(b.worth), COUNT(CASE WHEN p.worth > b.worth THEN 1 END), COUNT(CASE WHEN p.worth < b.worth THEN 1 END),
                  COALESCE(SUM(p.worth - b.worth), 0)
           FROM $DAY p JOIN price_series s ON s.id = p.series_id JOIN card c ON c.id = s.card_id LEFT JOIN $DAY b ON b.series_id = p.series_id
           WHERE p.worth IS NOT NULL AND s.source = ? AND s.currency = ? AND c.removed = FALSE GROUP BY s.language""",
        { rs, _ -> Totals(source, currency, before, listOf<Any>(rs.getString(1)) + (2..7).map(rs::getLong)) }, day, before ?: NO_DAY, source, currency,
    )

    private fun jumps(source: String, currency: String, day: Long, before: Long): List<Array<Any?>> = jdbc.query(
        """SELECT p.series_id, b.worth, b.market, p.worth, p.market
           FROM $DAY p JOIN $DAY b ON b.series_id = p.series_id JOIN price_series s ON s.id = p.series_id JOIN card c ON c.id = s.card_id
           WHERE $JUMP AND s.source = ? AND s.currency = ? AND c.removed = FALSE""",
        { rs, _ -> arrayOf<Any?>(day, rs.getLong(1), before, rs.getLong(2), rs.amount(3) == null, rs.getLong(4), rs.amount(5) == null) },
        day, before, source, currency,
    )

    private fun save(day: Long, totals: List<Totals>, jumps: List<Array<Any?>>) {
        jdbc.update("DELETE FROM price_day WHERE day = ?", day)
        for (it in totals) {
            jdbc.update(
                """INSERT INTO price_day (source, currency, day, day_before, language, prices, value, compared, rose, fell, from_prices)
                   VALUES (?, ?, ?, CAST(? AS INTEGER), ?, ?, ?, ?, ?, ?, ?)""",
                it.source, it.currency, day, it.before, *it.numbers.toTypedArray(),
            )
        }
        jdbc.update("DELETE FROM price_jump WHERE day = ?", day)
        jdbc.batchUpdate("INSERT INTO price_jump (day, series_id, day_before, amount_before, offer_before, amount, offer) VALUES (?, ?, ?, ?, ?, ?, ?)", jumps)
    }

    /** The day that is compared with [day]. One that isn't worked out yet isn't found, and needn't be. */
    private fun next(source: String, currency: String, day: Long): List<Long> =
        jdbc.query("SELECT MIN(day) FROM price_day WHERE source = ? AND currency = ? AND day > ?", { rs, _ -> rs.amount(1) }, source, currency, day).filterNotNull()

    private fun again(day: Long) {
        jdbc.update("UPDATE price_day_work SET todo = TRUE, marks = marks + 1 WHERE day = ?", day)
    }

    companion object {
        /** A price that is this many times what it was looks like a fault, or a price that was that many times what it is... */
        const val TIMES = 10

        /** ...when the higher of the two is at least this, in hundredths. For less, a few cents are many times. */
        const val AT_LEAST = 500

        /** The same as [JUMP]. */
        fun isJump(before: Long, after: Long) = maxOf(before, after).let { it >= AT_LEAST && it / TIMES >= minOf(before, after) }

        /** Divided and not multiplied, as ten times the highest amount is too much for the column. */
        private const val JUMP =
            "((p.worth >= $AT_LEAST AND p.worth / $TIMES >= b.worth) OR (b.worth >= $AT_LEAST AND b.worth / $TIMES >= p.worth))"

        /** The prices of one day, with what a card is worth as in the app. */
        private const val DAY = "(SELECT series_id, market, COALESCE(market, low) AS worth FROM price_point WHERE day = ?)"
        private const val MARK = "ON CONFLICT (day) DO UPDATE SET todo = TRUE, marks = price_day_work.marks + 1"
        private const val NO_DAY = -1_000_000_000L
        private val log = LoggerFactory.getLogger(PriceDays::class.java)!!
    }
}
