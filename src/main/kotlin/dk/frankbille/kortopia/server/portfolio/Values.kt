package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.catalog.prices.dayText
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.feed.Position
import dk.frankbille.kortopia.server.web.invalid
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.sql.ResultSet
import java.sql.Types
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class PortfolioValues(val cursor: String, val more: Boolean, val days: List<PortfolioDay>)

data class PortfolioDay(
    val day: String, val source: String, val currency: String, val value: Long, val copies: Int, val unpriced: Int, val olderPrice: Int,
    val fromPrices: Long?, val fromCards: Long?,
)

/**
 * What each portfolio was worth on each day. **Every statement is limited to one user's rows**, as in [Portfolio].
 *
 * Whoever changes a portfolio or a price [marks][changed] the days it touches in the same transaction, and calls [wake] afterwards. The days are
 * then worked out here, one user at a time and without holding a lock meanwhile, so nobody has to wait for it.
 */
@Component
class Values(private val db: Database, private val cursors: CursorService) {
    private val jdbc = db.jdbc
    private val calculation = ValueCalculation(db)
    private val worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("values").daemon().factory())
    private val waiting = AtomicBoolean()

    // Reading ---------------------------------------------------------------------------------------------------------

    fun changes(user: String, cursor: String?, limit: Int?): PortfolioValues {
        val most = limit ?: 5000
        if (most !in 1..10_000) throw invalid("limit must be from 1 to 10000")
        val scope = "values $user"
        val head = jdbc.query("SELECT rev FROM portfolio_value_work WHERE user_id = ?", { rs, _ -> rs.getLong(1) }, user).firstOrNull() ?: 0
        val from = cursors.read(scope, cursor, head)
        val (day, source, currency) = key(from.key)
        val rows = jdbc.query(
            """SELECT day, source, currency, value, copies, unpriced, older_price, from_prices, from_cards, rev FROM portfolio_value
               WHERE user_id = ? AND rev <= ? AND (rev, day, source, currency) > (?, ?, ?, ?) ORDER BY rev, day, source, currency LIMIT ?""",
            { rs, _ -> row(rs) to Position(rs.getLong("rev"), "${rs.getLong("day")}.${rs.getString("source")}.${rs.getString("currency")}") },
            user, head, from.revision, day, source, currency, most + 1,
        )
        val page = rows.take(most)
        val more = rows.size > page.size
        val next = if (more) page.last().second else Position.after(head)
        return PortfolioValues(
            cursors.write(scope, next), more,
            page.map { (it, _) ->
                PortfolioDay(dayText(it.day), it.source, it.currency, it.value, it.copies, it.unpriced, it.olderPrice, it.fromPrices, it.fromCards)
            },
        )
    }

    /** What the user's cards are worth with the latest prices, for each source and currency. */
    fun now(user: String): List<ValueNow> = calculation.now(user)

    private fun key(text: String): Triple<Long, String, String> {
        if (text.isEmpty()) return Triple(Int.MIN_VALUE.toLong(), "", "")
        val parts = text.split('.')
        val day = parts[0].toIntOrNull()
        if (parts.size != 3 || day == null || '\u0000' in text) throw invalid("The cursor isn't one from this server")
        return Triple(day.toLong(), parts[1], parts[2])
    }

    // What has to be worked out ---------------------------------------------------------------------------------------

    /** The user's portfolio is another one from [day] on. In the transaction that changes it. */
    fun changed(user: String, day: Long) {
        jdbc.update(
            "INSERT INTO portfolio_value_work (user_id, rev, from_day, marks) VALUES (?, 0, ?, 1) ON CONFLICT (user_id) DO UPDATE SET $MARK",
            user, day, day, day,
        )
    }

    /** There is a new day with prices, and the ones from [day] on have to be worked out for everybody. */
    fun newDay(day: Long) {
        jdbc.update("UPDATE portfolio_value_work SET $MARK", day, day)
    }

    /** These cards have another price from [day] on. */
    fun repriced(cards: Collection<String>, day: Long) {
        for (part in cards.chunked(5000)) {
            jdbc.update(
                "UPDATE portfolio_value_work SET $MARK WHERE user_id IN (SELECT user_id FROM portfolio_copy WHERE card_id ${db.among})",
                day, day, db.list(part),
            )
        }
    }

    // Working it out --------------------------------------------------------------------------------------------------

    /** Call it when the transaction is over. Also at the start and once an hour, for what was left when the server stopped or something failed. */
    @EventListener(ApplicationReadyEvent::class)
    fun wake() {
        if (!worker.isShutdown && waiting.compareAndSet(false, true)) {
            worker.execute {
                waiting.set(false)
                work()
            }
        }
    }

    @PreDestroy
    fun stop() {
        worker.shutdown()
        worker.awaitTermination(10, TimeUnit.SECONDS)
    }

    private fun work() {
        val failed = HashSet<String>()
        while (true) {
            val users = try {
                jdbc.query("SELECT user_id FROM portfolio_value_work WHERE from_day IS NOT NULL") { rs, _ -> rs.getString(1) }.filterNot { it in failed }
            } catch (e: Exception) {
                return log.error("Couldn't see which portfolios to work out", e)
            }
            if (users.isEmpty()) return
            for (user in users) {
                if (worker.isShutdown) return
                try {
                    workOut(user)
                } catch (e: Exception) {
                    failed += user
                    log.error("The value of a portfolio couldn't be worked out. It is tried again within an hour", e)
                }
            }
        }
    }

    private fun workOut(user: String) {
        val (from, marks) = jdbc.query(
            "SELECT from_day, marks FROM portfolio_value_work WHERE user_id = ? AND from_day IS NOT NULL", { rs, _ -> rs.getLong(1) to rs.getLong(2) }, user,
        ).firstOrNull() ?: return
        val days = calculation.days(user, from)
        db.write {
            // The user's row first, as when a portfolio is written or a user deleted, so that two can't wait for each other.
            if (jdbc.query("UPDATE app_user SET portfolio_rev = portfolio_rev WHERE id = ? RETURNING id", { _, _ -> true }, user).isEmpty()) return@write
            val (rev, marksNow) = jdbc.query(
                "UPDATE portfolio_value_work SET marks = marks WHERE user_id = ? RETURNING rev, marks", { rs, _ -> rs.getLong(1) to rs.getLong(2) }, user,
            ).single()
            // Something changed while the days were worked out, and they may have some of it. The user is still marked, so they are done again.
            if (marksNow != marks) return@write
            val written = save(user, days, rev + 1)
            jdbc.update("UPDATE portfolio_value_work SET from_day = NULL, rev = ? WHERE user_id = ?", if (written) rev + 1 else rev, user)
        }
    }

    /** Only the days that are another than before, so that the phones hear of nothing else. */
    private fun save(user: String, days: List<ValueDay>, rev: Long): Boolean {
        if (days.isEmpty()) return false
        val before = jdbc.query(
            """SELECT day, source, currency, value, copies, unpriced, older_price, from_prices, from_cards FROM portfolio_value
               WHERE user_id = ? AND day >= ?""",
            { rs, _ -> row(rs) }, user, days.minOf { it.day },
        ).toHashSet()
        val new = days.filterNot { it in before }
        for (part in new.chunked(1000)) {
            jdbc.batchUpdate(
                """INSERT INTO portfolio_value (user_id, source, currency, day, value, copies, unpriced, older_price, from_prices, from_cards, rev)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (user_id, source, currency, day) DO UPDATE SET
                   value = excluded.value, copies = excluded.copies, unpriced = excluded.unpriced, older_price = excluded.older_price,
                   from_prices = excluded.from_prices, from_cards = excluded.from_cards, rev = excluded.rev""",
                part.map {
                    arrayOf<Any?>(user, it.source, it.currency, it.day, it.value, it.copies, it.unpriced, it.olderPrice, it.fromPrices, it.fromCards, rev)
                },
                TYPES,
            )
        }
        return new.isNotEmpty()
    }

    private fun row(rs: ResultSet): ValueDay {
        fun orNull(column: String) = rs.getLong(column).takeUnless { rs.wasNull() }
        return ValueDay(
            rs.getString("source"), rs.getString("currency"), rs.getLong("day"), rs.getLong("value"), rs.getInt("copies"), rs.getInt("unpriced"),
            rs.getInt("older_price"), orNull("from_prices"), orNull("from_cards"),
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(Values::class.java)!!

        /** With the day twice. The earliest one counts. */
        const val MARK = "marks = portfolio_value_work.marks + 1, " +
            "from_day = CASE WHEN portfolio_value_work.from_day < ? THEN portfolio_value_work.from_day ELSE ? END"

        val TYPES = intArrayOf(
            Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.INTEGER, Types.BIGINT, Types.INTEGER, Types.INTEGER, Types.INTEGER, Types.BIGINT,
            Types.BIGINT, Types.BIGINT,
        )
    }
}
