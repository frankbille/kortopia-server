package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.catalog.prices.PriceDays
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import java.time.Duration
import java.time.LocalDate
import kotlin.random.Random
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate

/** The totals of prices for each day. Today is 2030-06-15, and everything here is made up. */
class PriceDaysTest {
    private val server = Server.shared
    private lateinit var sync: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.sync()
        deliverCards(sync)
    }

    @Test
    fun `the first day has no day before it, and nothing is compared`() {
        sync.prices(day(10), price("en/mh-1", 100), price("en/mh-2", null, low = 50), price("en/mh-3", null))

        server.assertRight()
        assertThat(totals()).containsExactly(Total(day(10), "en", 2, 150, null, 0, 0, 0, 0))
        assertThat(jumps()).isEmpty()
    }

    @Test
    fun `counts what rose, fell, stayed, came and went, and never mixes languages, sources or currencies`() {
        sync.prices(
            day(13), price("en/mh-1", 100), price("en/mh-2", 200), price("en/mh-3", 300), price("en/mh-5", 500),
            price("ja/mh-1", 1000), price("ja/mh-2", 50),
        )
        sync.prices(day(13), price("en/mh-1", 7000), source = "tcgplayer", currency = "USD")
        sync.prices(
            day(14), price("en/mh-1", 150), price("en/mh-2", 180), price("en/mh-3", 300), price("en/mh-4", 400),
            price("ja/mh-1", 900), price("ja/mh-2", null),
        )
        sync.prices(day(14), price("en/mh-1", 6000), source = "tcgplayer", currency = "USD")
        // The same source in another currency is something else again.
        sync.prices(day(14), price("en/mh-1", 9), currency = "USD")

        server.assertRight()
        assertThat(totals()).containsExactly(
            Total(day(13), "en", 4, 1100, null, 0, 0, 0, 0),
            Total(day(13), "ja", 2, 1050, null, 0, 0, 0, 0),
            Total(day(14), "en", 4, 1030, day(13), 3, 1, 1, 30),
            Total(day(14), "ja", 1, 900, day(13), 1, 0, 1, -100),
        )
        assertThat(totals("tcgplayer", "USD")).containsExactly(
            Total(day(13), "en", 1, 7000, null, 0, 0, 0, 0),
            Total(day(14), "en", 1, 6000, day(13), 1, 0, 1, -1000),
        )
        assertThat(totals("cardmarket", "USD")).containsExactly(Total(day(14), "en", 1, 9, null, 0, 0, 0, 0))
    }

    @Test
    fun `a missing day is compared over, and is right when it comes late`() {
        sync.prices(day(10), price("en/mh-1", 100), price("en/mh-2", 200))
        // Another source in between isn't the day before.
        sync.prices(day(11), price("en/mh-1", 1), source = "tcgplayer", currency = "USD")
        sync.prices(day(12), price("en/mh-1", 130), price("en/mh-2", 170))

        server.assertRight()
        assertThat(totals()).containsExactly(
            Total(day(10), "en", 2, 300, null, 0, 0, 0, 0),
            Total(day(12), "en", 2, 300, day(10), 2, 1, 1, 0),
        )

        sync.prices(day(11), price("en/mh-1", 120), price("en/mh-2", 150), price("en/mh-3", 10))

        server.assertRight()
        assertThat(totals()).containsExactly(
            Total(day(10), "en", 2, 300, null, 0, 0, 0, 0),
            Total(day(11), "en", 3, 280, day(10), 2, 1, 1, -30),
            Total(day(12), "en", 2, 300, day(11), 2, 2, 0, 30),
        )
    }

    @Test
    fun `a day delivered again is right, and so is the next one`() {
        sync.prices(day(10), price("en/mh-1", 100), price("en/mh-2", 200))
        sync.prices(day(11), price("en/mh-1", 150), price("en/mh-2", 250))
        server.assertRight()
        assertThat(totals().last()).isEqualTo(Total(day(11), "en", 2, 400, day(10), 2, 2, 0, 100))

        // Swapped: the total of the day is the same, but what rose and fell the next day isn't.
        sync.prices(day(10), price("en/mh-1", 200), price("en/mh-2", 100))

        server.assertRight()
        assertThat(totals()).containsExactly(
            Total(day(10), "en", 2, 300, null, 0, 0, 0, 0),
            Total(day(11), "en", 2, 400, day(10), 2, 1, 1, 100),
        )

        sync.prices(day(11), price("en/mh-1", 500), price("en/mh-2", 600))
        server.assertRight()
        assertThat(totals().last()).isEqualTo(Total(day(11), "en", 2, 1100, day(10), 2, 2, 0, 800))
    }

    @Test
    fun `a swap moves the jump of the next day, though no total of the day changes`() {
        sync.prices(day(10), price("en/mh-1", 100), price("en/mh-2", 1000))
        sync.prices(day(11), price("en/mh-1", 1000), price("en/mh-2", 1000))
        server.assertRight()
        assertThat(jumps()).containsExactly(Jump(day(11), "en/mh-1", day(10), 100, false, 1000, false))

        sync.prices(day(10), price("en/mh-1", 1000), price("en/mh-2", 100))

        server.assertRight()
        assertThat(jumps()).containsExactly(Jump(day(11), "en/mh-2", day(10), 100, false, 1000, false))
    }

    @Test
    fun `a day that loses all its prices is no longer the day before`() {
        sync.prices(day(10), price("en/mh-1", 100))
        sync.prices(day(11), price("en/mh-1", 200))
        sync.prices(day(12), price("en/mh-1", 300))
        server.assertRight()

        sync.prices(day(11), price("en/mh-1", null))

        server.assertRight()
        assertThat(totals()).containsExactly(
            Total(day(10), "en", 1, 100, null, 0, 0, 0, 0),
            Total(day(12), "en", 1, 300, day(10), 1, 1, 0, 200),
        )
    }

    @Test
    fun `days in any order, some twice, with cards removed and brought back, end up right`() {
        for (seed in listOf(7, 2030)) {
            server.reset()
            sync = server.sync()
            deliverCards(sync)
            val random = Random(seed)
            val gone = HashSet<String>()
            val order = ((1..12).toList() + listOf(2, 3, 5, 8, 11, 12)).shuffled(random)
            for ((step, number) in order.withIndex()) {
                for ((source, currency) in listOf("cardmarket" to "EUR", "tcgplayer" to "USD")) {
                    val lines = CARDS.filter { it !in gone && random.nextInt(4) > 0 }.map {
                        when (random.nextInt(6)) {
                            0 -> price(it, null)
                            1 -> price(it, null, low = AMOUNTS.random(random))
                            else -> price(it, AMOUNTS.random(random), low = 1)
                        }
                    }
                    if (lines.isNotEmpty()) sync.prices(day(number), *lines.toTypedArray(), source = source, currency = currency)
                }
                if (step % 3 == 2) {
                    val id = CARDS.random(random)
                    if (gone.remove(id)) sync.cards(card(id, setId(id))) else sync.cards(removed(id)).also { gone.add(id) }
                }
            }

            server.assertRight()
            assertThat(totals()).describedAs("seed $seed").isNotEmpty()
            assertThat(jumps()).describedAs("seed $seed").isNotEmpty()
        }
    }

    @Test
    fun `a removed card leaves all days, and is back on all of them when it comes back`() {
        sync.prices(day(10), price("en/mh-1", 100), price("en/mh-2", 200))
        sync.prices(day(11), price("en/mh-1", 1100))
        sync.prices(day(12), price("en/mh-1", 110), price("en/mh-2", 5000))
        server.assertRight()
        val totals = totals()
        val jumps = jumps()
        assertThat(totals.map { it.prices }).containsExactly(2L, 1L, 2L)
        assertThat(jumps.map { it.card }).containsExactly("en/mh-1", "en/mh-1")

        sync.cards(removed("en/mh-1"))

        server.assertRight()
        assertThat(totals()).containsExactly(
            Total(day(10), "en", 1, 200, null, 0, 0, 0, 0),
            Total(day(12), "en", 1, 5000, day(10), 1, 1, 0, 4800),
        )
        assertThat(jumps()).containsExactly(Jump(day(12), "en/mh-2", day(10), 200, false, 5000, false))

        sync.cards(card("en/mh-1"))

        server.assertRight()
        assertThat(totals()).isEqualTo(totals)
        assertThat(jumps()).isEqualTo(jumps)
    }

    @Test
    fun `a removal that is refused marks nothing`() {
        sync.prices(day(10), price("en/mh-1", 100), price("en/mh-2", 200))
        server.assertRight()
        val work = work()
        val totals = totals()

        val refused = sync.deliver("/ingest/cards?allowRemovals=1", listOf(removed("en/mh-1"), removed("en/mh-2")))

        assertThat(refused.status).isEqualTo(422)
        assertThat(refused["code"].asString()).isEqualTo("too_many_removals")
        assertThat(work()).isEqualTo(work)
        assertThat(totals()).isEqualTo(totals)
        server.assertRight()
    }

    // With a server of its own, as the hourly look at the days would disturb the shared one.
    @Test
    fun `a delivery with nothing new marks nothing, and another lowest offer changes no totals`() {
        Server().use { own ->
            val sync = own.sync()
            deliverCards(sync)
            sync.prices(day(10), price("en/mh-1", 100, low = 50), price("en/mh-2", 200))
            sync.prices(day(11), price("en/mh-1", 110, low = 50))
            own.assertRight()
            val work = work(own)
            val totals = totals(of = own)

            assertThat(sync.prices(day(10), price("en/mh-1", 100, low = 50), price("en/mh-2", 200)).counts()).containsExactly(0, 0, 2, 0)
            sync.cards(card("en/mh-1"), card("en/mh-2", more = arrayOf("name" to "Pebblit of the moss")))
            sync.cards(removed("en/mh-5"))
            sync.cards(card("en/mh-5"))
            own.settled()

            assertThat(work(own)).isEqualTo(work)

            sync.prices(day(10), price("en/mh-1", 100, low = 1))

            own.assertRight()
            assertThat(totals(of = own)).isEqualTo(totals)
            assertThat(work(own).map { it[1] }).containsExactly(work[0][1] as Long + 1, work[1][1] as Long + 1)
        }
    }

    @Test
    fun `whatever is wrong or missing is made right again`() {
        sync.prices(day(10), price("en/mh-1", 100), price("ja/mh-1", 100))
        sync.prices(day(11), price("en/mh-1", 2000), price("ja/mh-1", 90))
        sync.prices(day(12), price("en/mh-1", 2100), price("ja/mh-1", 95))
        sync.prices(day(13), price("en/mh-1", 2200))
        server.assertRight()
        val totals = totals()
        val jumps = jumps()
        val jdbc = server.db.jdbc

        jdbc.update("UPDATE price_day SET value = 1, rose = 9, day_before = NULL WHERE day = ?", epochDay(12))
        jdbc.update("DELETE FROM price_day WHERE day = ?", epochDay(11))
        jdbc.update("DELETE FROM price_day_work WHERE day IN (?, ?)", epochDay(10), epochDay(11))
        jdbc.update("DELETE FROM price_jump")
        jdbc.update("INSERT INTO price_jump VALUES (?, 1, ?, 1, ?, 1000, ?)", epochDay(13), epochDay(12), false, false)

        server.bean<PriceDays>().check(rounds = 1)

        server.assertRight()
        assertThat(totals()).isEqualTo(totals)
        assertThat(jumps()).isEqualTo(jumps)

        // As after an older version: prices that nobody has marked, and nothing worked out.
        for (table in listOf("price_day", "price_jump", "price_day_work")) jdbc.update("DELETE FROM $table")

        server.bean<PriceDays>().check()

        server.assertRight()
        assertThat(totals()).isEqualTo(totals)
        assertThat(jumps()).isEqualTo(jumps)
    }

    @Test
    fun `each look takes the days that were worked out longest ago, a 24th of them`() {
        Server().use { own ->
            val sync = own.sync()
            deliverCards(sync)
            for (number in 1..30) sync.prices(LocalDate.parse("2030-05-01").plusDays(number.toLong()).toString(), price("en/mh-1", 100L + number))
            own.assertRight()
            val days = own.db.jdbc.queryForList("SELECT day FROM price_day_work ORDER BY day", Long::class.java)
            assertThat(days).hasSize(30)
            own.db.jdbc.update("UPDATE price_day_work SET done_at = 1 WHERE day IN (?, ?)", days[17], days[25])

            fun workedOutAt(time: Long) =
                own.db.jdbc.queryForList("SELECT day FROM price_day_work WHERE done_at = ? ORDER BY day", Long::class.java, time)

            own.clock.forward(Duration.ofHours(1))
            own.bean<PriceDays>().check()
            own.settled()
            assertThat(workedOutAt(own.clock.millis())).containsExactly(days[17], days[25])

            own.clock.forward(Duration.ofHours(1))
            own.bean<PriceDays>().check()
            own.settled()
            assertThat(workedOutAt(own.clock.millis())).containsExactly(days[0], days[1])
            own.assertRight()
        }
    }

    @Test
    fun `goes on where it stopped when the server starts again`() {
        val own = Server(
            prepare = { database ->
                Flyway.configure().dataSource(database).load().migrate()
                val jdbc = JdbcTemplate(database)
                jdbc.update("INSERT INTO card_set VALUES (?, ?, ?, ?, ?, ?)", "en/mh", "en", """{"id":"en/mh","name":"Moss Hollow"}""", false, 1, 0)
                jdbc.update(
                    "INSERT INTO card (id, set_id, language, position, body, details, removed, rev, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    "en/mh-1", "en/mh", "en", 1, """{"id":"en/mh-1","set":"en/mh","name":"Pebblit","number":"1"}""", "{}", false, 1, 0,
                )
                jdbc.update(
                    "INSERT INTO price_series (id, card_id, language, version, source, currency, day, market, low, rev) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)",
                    1, "en/mh-1", "en", "normal", "cardmarket", "EUR", epochDay(12), 3000, 1,
                )
                jdbc.update("INSERT INTO price_source (source, currency, day) VALUES (?, ?, ?)", "cardmarket", "EUR", epochDay(12))
                for ((number, amount) in listOf(10 to 100, 11 to 200, 12 to 3000)) {
                    jdbc.update("INSERT INTO price_point (series_id, day, market, low) VALUES (?, ?, ?, NULL)", 1, epochDay(number), amount)
                }
                // The first day was done, the second was marked and not done, and nobody said anything about the third.
                jdbc.update("INSERT INTO price_day VALUES (?, ?, ?, ?, 1, 100, NULL, 0, 0, 0, 0)", "cardmarket", "EUR", epochDay(10), "en")
                jdbc.update("INSERT INTO price_day_work VALUES (?, ?, ?, 1, 5)", epochDay(10), false, false)
                jdbc.update("INSERT INTO price_day_work VALUES (?, ?, ?, 1, 0)", epochDay(11), true, true)
            },
        )
        own.use {
            own.assertRight()
            assertThat(totals(of = own)).containsExactly(
                Total(day(10), "en", 1, 100, null, 0, 0, 0, 0),
                Total(day(11), "en", 1, 200, day(10), 1, 1, 0, 100),
                Total(day(12), "en", 1, 3000, day(11), 1, 1, 0, 2800),
            )
            assertThat(jumps(of = own)).containsExactly(Jump(day(12), "en/mh-1", day(11), 200, false, 3000, false))
        }
    }

    @Test
    fun `lists prices that are ten times what they were, or the other way around, from 5`() {
        val pairs = listOf(
            400L to 4000L, 40L to 499L, 50L to 500L, 4000L to 400L, 401L to 4000L, 0L to 500L, 500L to 50L, 499L to 0L, 0L to 0L,
            5000L to 501L, 4009L to 400L, 200_000_000L to 2_000_000_000L, 200_000_001L to 2_000_000_000L, 2_000_000_000L to 0L,
            0L to 2_000_000_000L,
        )
        val listed = listOf(0, 2, 3, 5, 6, 10, 11, 13, 14)
        val ids = pairs.indices.map { "en/mh-${100 + it}" }
        sync.cards(*ids.map { card(it) }.toTypedArray())

        sync.prices(day(10), *pairs.mapIndexed { i, pair -> price(ids[i], pair.first) }.toTypedArray())
        sync.prices(day(11), *pairs.mapIndexed { i, pair -> price(ids[i], pair.second) }.toTypedArray())

        server.assertRight()
        assertThat(jumps()).containsExactlyInAnyOrderElementsOf(
            listed.map { Jump(day(11), ids[it], day(10), pairs[it].first, false, pairs[it].second, false) },
        )
        assertThat(pairs.indices.filter { PriceDays.isJump(pairs[it].first, pairs[it].second) }).isEqualTo(listed)
    }

    @Test
    fun `says which side of a jump is only the lowest offer`() {
        sync.prices(
            day(10), price("en/mh-1", null, low = 100), price("en/mh-2", 100), price("en/mh-3", null, low = 100), price("en/mh-4", 100, low = 5000),
            price("en/mh-5", null),
        )
        sync.prices(
            day(11), price("en/mh-1", 1000), price("en/mh-2", null, low = 1000), price("en/mh-3", null, low = 1000), price("en/mh-4", 110, low = 1),
            price("en/mh-5", 9000),
        )

        server.assertRight()
        assertThat(jumps()).containsExactlyInAnyOrder(
            Jump(day(11), "en/mh-1", day(10), 100, true, 1000, false),
            Jump(day(11), "en/mh-2", day(10), 100, false, 1000, true),
            Jump(day(11), "en/mh-3", day(10), 100, true, 1000, true),
        )
    }

    @Test
    fun `the phones hear nothing of the days being worked out`() {
        sync.prices(day(10), price("en/mh-1", 100))
        sync.prices(day(11), price("en/mh-1", 2000))
        server.assertRight()
        val phone = server.signedIn("reader")
        val cursor = phone.get("/changes/prices")["cursor"].asString()
        fun feeds() = server.db.jdbc.queryForList("SELECT * FROM feed ORDER BY name").map { it.toString() }
        val before = feeds()
        for (table in listOf("price_day", "price_jump", "price_day_work")) server.db.jdbc.update("DELETE FROM $table")

        server.bean<PriceDays>().check(rounds = 1)

        server.assertRight()
        assertThat(feeds()).isEqualTo(before)
        val changes = phone.get("/changes/prices?cursor=$cursor")
        assertThat(changes["prices"].size()).isZero()
        assertThat(changes["cursor"].asString()).isEqualTo(cursor)
    }

    // What is stored ---------------------------------------------------------------------------------------------------

    private data class Total(
        val day: String, val language: String, val prices: Long, val value: Long, val dayBefore: String?, val compared: Long, val rose: Long,
        val fell: Long, val fromPrices: Long,
    )

    private data class Jump(
        val day: String, val card: String, val dayBefore: String, val before: Long, val offerBefore: Boolean, val amount: Long, val offer: Boolean,
    )

    private fun totals(source: String = "cardmarket", currency: String = "EUR", of: Server = server): List<Total> = of.db.jdbc.query(
        """SELECT day, language, prices, value, day_before, compared, rose, fell, from_prices FROM price_day WHERE source = ? AND currency = ?
           ORDER BY day, language""",
        { rs, _ ->
            val before = rs.getLong(5).takeUnless { rs.wasNull() }
            Total(
                date(rs.getLong(1)), rs.getString(2), rs.getLong(3), rs.getLong(4), before?.let(::date), rs.getLong(6), rs.getLong(7), rs.getLong(8),
                rs.getLong(9),
            )
        },
        source, currency,
    )

    private fun jumps(of: Server = server): List<Jump> = of.db.jdbc.query(
        """SELECT j.day, s.card_id, j.day_before, j.amount_before, j.offer_before, j.amount, j.offer FROM price_jump j
           JOIN price_series s ON s.id = j.series_id ORDER BY j.day, s.card_id, s.source""",
    ) { rs, _ ->
        Jump(date(rs.getLong(1)), rs.getString(2), date(rs.getLong(3)), rs.getLong(4), rs.getBoolean(5), rs.getLong(6), rs.getBoolean(7))
    }

    private fun work(of: Server = server): List<List<Any>> = of.db.jdbc.query("SELECT day, marks, done_at FROM price_day_work ORDER BY day") { rs, _ ->
        listOf<Any>(rs.getLong(1), rs.getLong(2), rs.getLong(3))
    }

    // What should be stored ---------------------------------------------------------------------------------------------

    private class Point(val series: Long, val source: String, val currency: String, val language: String, val day: Long, val market: Long?, val low: Long?) {
        val worth get() = market ?: low
    }

    /** Waits, and compares what is stored with what is counted here from all the prices. */
    private fun Server.assertRight() {
        settled()
        val points = db.jdbc.query(
            """SELECT s.id, s.source, s.currency, s.language, p.day, p.market, p.low, c.removed
               FROM price_point p JOIN price_series s ON s.id = p.series_id JOIN card c ON c.id = s.card_id""",
        ) { rs, _ ->
            val market = rs.getLong(6).takeUnless { rs.wasNull() }
            val low = rs.getLong(7).takeUnless { rs.wasNull() }
            Point(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5), market, low) to rs.getBoolean(8)
        }.filter { (point, removed) -> !removed && point.worth != null }.map { it.first }

        val totals = ArrayList<List<Any?>>()
        val jumps = ArrayList<List<Any?>>()
        for ((origin, ofOrigin) in points.groupBy { it.source to it.currency }) {
            var before: Long? = null
            var earlier = emptyMap<Long, Point>()
            for ((day, ofDay) in ofOrigin.groupBy { it.day }.toSortedMap()) {
                for ((language, ofLanguage) in ofDay.groupBy { it.language }) {
                    val both = ofLanguage.mapNotNull { now -> earlier[now.series]?.let { now.worth!! - it.worth!! } }
                    totals += listOf(
                        origin.first, origin.second, day, language, ofLanguage.size.toLong(), ofLanguage.sumOf { it.worth!! }, before,
                        both.size.toLong(), both.count { it > 0 }.toLong(), both.count { it < 0 }.toLong(), both.sum(),
                    )
                }
                for (now in ofDay) {
                    val then = earlier[now.series] ?: continue
                    val higher = maxOf(then.worth!!, now.worth!!)
                    if (higher >= 500 && higher / 10 >= minOf(then.worth!!, now.worth!!)) {
                        jumps += listOf(day, now.series, before, then.worth, then.market == null, now.worth, now.market == null)
                    }
                }
                before = day
                earlier = ofDay.associateBy { it.series }
            }
        }

        val storedTotals = db.jdbc.query(
            "SELECT source, currency, day, language, prices, value, day_before, compared, rose, fell, from_prices FROM price_day",
        ) { rs, _ ->
            val dayBefore = rs.getLong(7).takeUnless { rs.wasNull() }
            listOf<Any?>(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getString(4), rs.getLong(5), rs.getLong(6), dayBefore) +
                (8..11).map(rs::getLong)
        }
        val storedJumps = db.jdbc.query("SELECT day, series_id, day_before, amount_before, offer_before, amount, offer FROM price_jump") { rs, _ ->
            listOf<Any?>(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getBoolean(5), rs.getLong(6), rs.getBoolean(7))
        }
        assertThat(storedTotals).containsExactlyInAnyOrderElementsOf(totals)
        assertThat(storedJumps).containsExactlyInAnyOrderElementsOf(jumps)
    }

    private fun deliverCards(sync: Client) {
        sync.sets(set("en/mh"), set("ja/mh"))
        sync.cards(*CARDS.map { card(it, setId(it)) }.toTypedArray())
    }

    private fun setId(card: String) = card.substringBefore('-')

    private fun day(number: Int) = "2030-06-%02d".format(number)

    private fun epochDay(number: Int) = LocalDate.parse(day(number)).toEpochDay()

    private fun date(epochDay: Long) = LocalDate.ofEpochDay(epochDay).toString()

    private companion object {
        val CARDS = (1..5).map { "en/mh-$it" } + (1..2).map { "ja/mh-$it" }

        /** Some far apart, so that there are jumps among them. */
        val AMOUNTS = listOf(0L, 40L, 50L, 100L, 120L, 499L, 500L, 900L, 5000L, 5000L, 2_000_000_000L)
    }
}
