package dk.frankbille.kortopia.server.price.statistics

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.time.LocalDate
import kotlin.random.Random

/** The totals of prices for each day. Today is 2030-06-15, and everything here is made up. */
class PriceDayServiceTest {

    private val server = Server.shared

    private lateinit var sync: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.sync()
        deliverCards(sync)
    }

    // What is stored --------------------------------------------------------------------------------------------------

    private fun readTotals(
        source: String = "cardmarket",
        currency: String = "EUR",
        of: Server = server,
    ): List<StoredTotal> =
        of.jdbcTemplate.query(
            """SELECT day, language, prices, value, day_before, compared, rose, fell, from_prices FROM price_day
               WHERE source = ? AND currency = ?
           ORDER BY day, language""",
            { row, _ ->
                val before = row.getLong(5).takeUnless { row.wasNull() }
                StoredTotal(
                    formatDate(row.getLong(1)),
                    row.getString(2),
                    row.getLong(3),
                    row.getLong(4),
                    before?.let(::formatDate),
                    row.getLong(6),
                    row.getLong(7),
                    row.getLong(8),
                    row.getLong(9),
                )
            },
            source,
            currency,
        )

    private fun readJumps(of: Server = server): List<StoredJump> =
        of.jdbcTemplate.query(
            """SELECT j.day, s.card_id, j.day_before, j.amount_before, j.offer_before, j.amount, j.offer FROM
               price_jump j
           JOIN price_series s ON s.id = j.series_id ORDER BY j.day, s.card_id, s.source""",
        ) { row, _ ->
            StoredJump(
                formatDate(row.getLong(1)),
                row.getString(2),
                formatDate(row.getLong(3)),
                row.getLong(4),
                row.getBoolean(5),
                row.getLong(6),
                row.getBoolean(7),
            )
        }

    private fun readWork(of: Server = server): List<List<Any>> =
        of.jdbcTemplate.query("SELECT day, marks, done_at FROM price_day_work ORDER BY day") { row, _ ->
            listOf<Any>(row.getLong(1), row.getLong(2), row.getLong(3))
        }

    // What should be stored -------------------------------------------------------------------------------------------

    /** Waits, and compares what is stored with what is counted here from all the prices. */
    private fun Server.assertRight() {
        settled()
        val points =
            jdbcTemplate
                .query(
                    """SELECT s.id, s.source, s.currency, s.language, p.day, p.market, p.low, c.removed
               FROM price_point p JOIN price_series s ON s.id = p.series_id JOIN card c ON c.id = s.card_id""",
                ) { row, _ ->
                    val market = row.getLong(6).takeUnless { row.wasNull() }
                    val low = row.getLong(7).takeUnless { row.wasNull() }
                    PricedPoint(
                        row.getLong(1),
                        row.getString(2),
                        row.getString(3),
                        row.getString(4),
                        row.getLong(5),
                        market,
                        low,
                    ) to
                        row.getBoolean(8)
                }.filter { (point, removed) -> !removed && point.worth != null }
                .map { it.first }

        val totals = ArrayList<List<Any?>>()
        val jumps = ArrayList<List<Any?>>()
        for ((origin, ofOrigin) in points.groupBy { it.source to it.currency }) {
            var before: Long? = null
            var earlier = emptyMap<Long, PricedPoint>()
            for ((day, ofDay) in ofOrigin.groupBy { it.day }.toSortedMap()) {
                for ((language, ofLanguage) in ofDay.groupBy { it.language }) {
                    val both = ofLanguage.mapNotNull { now -> earlier[now.series]?.let { now.worth!! - it.worth!! } }
                    totals +=
                        listOf(
                            origin.first,
                            origin.second,
                            day,
                            language,
                            ofLanguage.size.toLong(),
                            ofLanguage.sumOf { it.worth!! },
                            before,
                            both.size.toLong(),
                            both.count { it > 0 }.toLong(),
                            both.count { it < 0 }.toLong(),
                            both.sum(),
                        )
                }
                for (now in ofDay) {
                    val then = earlier[now.series] ?: continue
                    val higher = maxOf(then.worth!!, now.worth!!)
                    if (higher >= 500 && higher / 10 >= minOf(then.worth!!, now.worth!!)) {
                        jumps +=
                            listOf(
                                day,
                                now.series,
                                before,
                                then.worth,
                                then.market == null,
                                now.worth,
                                now.market == null,
                            )
                    }
                }
                before = day
                earlier = ofDay.associateBy { it.series }
            }
        }

        val storedTotals =
            jdbcTemplate.query(
                "SELECT source, currency, day, language, prices, value, day_before, compared, rose, fell, " +
                    "from_prices FROM price_day",
            ) { row, _ ->
                val dayBefore = row.getLong(7).takeUnless { row.wasNull() }
                listOf<Any?>(
                    row.getString(1),
                    row.getString(2),
                    row.getLong(3),
                    row.getString(4),
                    row.getLong(5),
                    row.getLong(6),
                    dayBefore,
                ) +
                    (8..11).map(row::getLong)
            }
        val storedJumps =
            jdbcTemplate.query(
                "SELECT day, series_id, day_before, amount_before, offer_before, amount, offer FROM price_jump",
            ) { row, _ ->
                listOf<Any?>(
                    row.getLong(1),
                    row.getLong(2),
                    row.getLong(3),
                    row.getLong(4),
                    row.getBoolean(5),
                    row.getLong(6),
                    row.getBoolean(7),
                )
            }
        assertThat(storedTotals).containsExactlyInAnyOrderElementsOf(totals)
        assertThat(storedJumps).containsExactlyInAnyOrderElementsOf(jumps)
    }

    private fun deliverCards(sync: Client) {
        sync.sets(set("en/mh"), set("ja/mh"))
        sync.cards(*CARDS.map { card(it, findSetId(it)) }.toTypedArray())
    }

    private fun findSetId(card: String) = card.substringBefore('-')

    private fun formatDay(number: Int) = "2030-06-%02d".format(number)

    private fun toEpochDay(number: Int) = LocalDate.parse(formatDay(number)).toEpochDay()

    private fun formatDate(epochDay: Long) = LocalDate.ofEpochDay(epochDay).toString()

    @Nested
    inner class Totals {

        @Test
        fun `the first day has no day before it, and nothing is compared`() {
            sync.prices(formatDay(10), price("en/mh-1", 100), price("en/mh-2", null, low = 50), price("en/mh-3", null))

            server.assertRight()
            assertThat(readTotals()).containsExactly(StoredTotal(formatDay(10), "en", 2, 150, null, 0, 0, 0, 0))
            assertThat(readJumps()).isEmpty()
        }

        @Test
        fun `counts what rose, fell, stayed, came and went, and never mixes languages, sources or currencies`() {
            sync.prices(
                formatDay(13),
                price("en/mh-1", 100),
                price("en/mh-2", 200),
                price("en/mh-3", 300),
                price("en/mh-5", 500),
                price("ja/mh-1", 1000),
                price("ja/mh-2", 50),
            )
            sync.prices(formatDay(13), price("en/mh-1", 7000), source = "tcgplayer", currency = "USD")
            sync.prices(
                formatDay(14),
                price("en/mh-1", 150),
                price("en/mh-2", 180),
                price("en/mh-3", 300),
                price("en/mh-4", 400),
                price("ja/mh-1", 900),
                price("ja/mh-2", null),
            )
            sync.prices(formatDay(14), price("en/mh-1", 6000), source = "tcgplayer", currency = "USD")
            // The same source in another currency is something else again.
            sync.prices(formatDay(14), price("en/mh-1", 9), currency = "USD")

            server.assertRight()
            assertThat(readTotals()).containsExactly(
                StoredTotal(formatDay(13), "en", 4, 1100, null, 0, 0, 0, 0),
                StoredTotal(formatDay(13), "ja", 2, 1050, null, 0, 0, 0, 0),
                StoredTotal(formatDay(14), "en", 4, 1030, formatDay(13), 3, 1, 1, 30),
                StoredTotal(formatDay(14), "ja", 1, 900, formatDay(13), 1, 0, 1, -100),
            )
            assertThat(readTotals("tcgplayer", "USD")).containsExactly(
                StoredTotal(formatDay(13), "en", 1, 7000, null, 0, 0, 0, 0),
                StoredTotal(formatDay(14), "en", 1, 6000, formatDay(13), 1, 0, 1, -1000),
            )
            assertThat(
                readTotals("cardmarket", "USD"),
            ).containsExactly(StoredTotal(formatDay(14), "en", 1, 9, null, 0, 0, 0, 0))
        }

        @Test
        fun `a missing day is compared over, and is right when it comes late`() {
            sync.prices(formatDay(10), price("en/mh-1", 100), price("en/mh-2", 200))
            // Another source in between isn't the day before.
            sync.prices(formatDay(11), price("en/mh-1", 1), source = "tcgplayer", currency = "USD")
            sync.prices(formatDay(12), price("en/mh-1", 130), price("en/mh-2", 170))

            server.assertRight()
            assertThat(readTotals()).containsExactly(
                StoredTotal(formatDay(10), "en", 2, 300, null, 0, 0, 0, 0),
                StoredTotal(formatDay(12), "en", 2, 300, formatDay(10), 2, 1, 1, 0),
            )

            sync.prices(formatDay(11), price("en/mh-1", 120), price("en/mh-2", 150), price("en/mh-3", 10))

            server.assertRight()
            assertThat(readTotals()).containsExactly(
                StoredTotal(formatDay(10), "en", 2, 300, null, 0, 0, 0, 0),
                StoredTotal(formatDay(11), "en", 3, 280, formatDay(10), 2, 1, 1, -30),
                StoredTotal(formatDay(12), "en", 2, 300, formatDay(11), 2, 2, 0, 30),
            )
        }

        @Test
        fun `a day delivered again is right, and so is the next one`() {
            sync.prices(formatDay(10), price("en/mh-1", 100), price("en/mh-2", 200))
            sync.prices(formatDay(11), price("en/mh-1", 150), price("en/mh-2", 250))
            server.assertRight()

            assertThat(
                readTotals().last(),
            ).isEqualTo(StoredTotal(formatDay(11), "en", 2, 400, formatDay(10), 2, 2, 0, 100))

            // Swapped: the total of the day is the same, but what rose and fell the next day isn't.
            sync.prices(formatDay(10), price("en/mh-1", 200), price("en/mh-2", 100))

            server.assertRight()
            assertThat(readTotals()).containsExactly(
                StoredTotal(formatDay(10), "en", 2, 300, null, 0, 0, 0, 0),
                StoredTotal(formatDay(11), "en", 2, 400, formatDay(10), 2, 1, 1, 100),
            )

            sync.prices(formatDay(11), price("en/mh-1", 500), price("en/mh-2", 600))
            server.assertRight()

            assertThat(
                readTotals().last(),
            ).isEqualTo(StoredTotal(formatDay(11), "en", 2, 1100, formatDay(10), 2, 2, 0, 800))
        }

        @Test
        fun `a day that loses all its prices is no longer the day before`() {
            sync.prices(formatDay(10), price("en/mh-1", 100))
            sync.prices(formatDay(11), price("en/mh-1", 200))
            sync.prices(formatDay(12), price("en/mh-1", 300))
            server.assertRight()

            sync.prices(formatDay(11), price("en/mh-1", null))

            server.assertRight()
            assertThat(readTotals()).containsExactly(
                StoredTotal(formatDay(10), "en", 1, 100, null, 0, 0, 0, 0),
                StoredTotal(formatDay(12), "en", 1, 300, formatDay(10), 1, 1, 0, 200),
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
                        val lines =
                            CARDS.filter { it !in gone && random.nextInt(4) > 0 }.map {
                                when (random.nextInt(6)) {
                                    0 -> price(it, null)
                                    1 -> price(it, null, low = AMOUNTS.random(random))
                                    else -> price(it, AMOUNTS.random(random), low = 1)
                                }
                            }
                        if (lines.isNotEmpty()) {
                            sync.prices(
                                formatDay(number),
                                *lines.toTypedArray(),
                                source = source,
                                currency = currency,
                            )
                        }
                    }
                    if (step % 3 == 2) {
                        val id = CARDS.random(random)
                        if (gone.remove(
                                id,
                            )
                        ) {
                            sync.cards(card(id, findSetId(id)))
                        } else {
                            sync.cards(removed(id)).also { gone.add(id) }
                        }
                    }
                }

                server.assertRight()
                assertThat(readTotals()).describedAs("seed $seed").isNotEmpty()
                assertThat(readJumps()).describedAs("seed $seed").isNotEmpty()
            }
        }
    }

    @Nested
    inner class Jumps {

        @Test
        fun `a swap moves the jump of the next day, though no total of the day changes`() {
            sync.prices(formatDay(10), price("en/mh-1", 100), price("en/mh-2", 1000))
            sync.prices(formatDay(11), price("en/mh-1", 1000), price("en/mh-2", 1000))
            server.assertRight()

            assertThat(
                readJumps(),
            ).containsExactly(StoredJump(formatDay(11), "en/mh-1", formatDay(10), 100, false, 1000, false))

            sync.prices(formatDay(10), price("en/mh-1", 1000), price("en/mh-2", 100))

            server.assertRight()
            assertThat(
                readJumps(),
            ).containsExactly(StoredJump(formatDay(11), "en/mh-2", formatDay(10), 100, false, 1000, false))
        }

        @Test
        fun `lists prices that are ten times what they were, or the other way around, from 5`() {
            val pairs =
                listOf(
                    400L to 4000L,
                    40L to 499L,
                    50L to 500L,
                    4000L to 400L,
                    401L to 4000L,
                    0L to 500L,
                    500L to 50L,
                    499L to 0L,
                    0L to 0L,
                    5000L to 501L,
                    4009L to 400L,
                    200_000_000L to 2_000_000_000L,
                    200_000_001L to 2_000_000_000L,
                    2_000_000_000L to 0L,
                    0L to 2_000_000_000L,
                )
            val listed = listOf(0, 2, 3, 5, 6, 10, 11, 13, 14)
            val ids = pairs.indices.map { "en/mh-${100 + it}" }
            sync.cards(*ids.map { card(it) }.toTypedArray())

            sync.prices(
                formatDay(10),
                *pairs.mapIndexed { index, pair -> price(ids[index], pair.first) }.toTypedArray(),
            )
            sync.prices(
                formatDay(11),
                *pairs
                    .mapIndexed {
                        index,
                        pair,
                        ->
                        price(ids[index], pair.second)
                    }.toTypedArray(),
            )

            server.assertRight()
            assertThat(readJumps()).containsExactlyInAnyOrderElementsOf(
                listed.map {
                    StoredJump(
                        formatDay(11),
                        ids[it],
                        formatDay(10),
                        pairs[it].first,
                        false,
                        pairs[it].second,
                        false,
                    )
                },
            )
            assertThat(pairs.indices.filter { JumpRule.isJump(pairs[it].first, pairs[it].second) }).isEqualTo(listed)
        }

        @Test
        fun `says which side of a jump is only the lowest offer`() {
            sync.prices(
                formatDay(10),
                price("en/mh-1", null, low = 100),
                price("en/mh-2", 100),
                price("en/mh-3", null, low = 100),
                price("en/mh-4", 100, low = 5000),
                price("en/mh-5", null),
            )
            sync.prices(
                formatDay(11),
                price("en/mh-1", 1000),
                price("en/mh-2", null, low = 1000),
                price("en/mh-3", null, low = 1000),
                price("en/mh-4", 110, low = 1),
                price("en/mh-5", 9000),
            )

            server.assertRight()
            assertThat(readJumps()).containsExactlyInAnyOrder(
                StoredJump(formatDay(11), "en/mh-1", formatDay(10), 100, true, 1000, false),
                StoredJump(formatDay(11), "en/mh-2", formatDay(10), 100, false, 1000, true),
                StoredJump(formatDay(11), "en/mh-3", formatDay(10), 100, true, 1000, true),
            )
        }
    }

    @Nested
    inner class WhatIsMarked {

        @Test
        fun `a removed card leaves all days, and is back on all of them when it comes back`() {
            sync.prices(formatDay(10), price("en/mh-1", 100), price("en/mh-2", 200))
            sync.prices(formatDay(11), price("en/mh-1", 1100))
            sync.prices(formatDay(12), price("en/mh-1", 110), price("en/mh-2", 5000))
            server.assertRight()
            val totals = readTotals()
            val jumps = readJumps()

            assertThat(totals.map { it.prices }).containsExactly(2L, 1L, 2L)
            assertThat(jumps.map { it.card }).containsExactly("en/mh-1", "en/mh-1")

            sync.cards(removed("en/mh-1"))

            server.assertRight()
            assertThat(readTotals()).containsExactly(
                StoredTotal(formatDay(10), "en", 1, 200, null, 0, 0, 0, 0),
                StoredTotal(formatDay(12), "en", 1, 5000, formatDay(10), 1, 1, 0, 4800),
            )
            assertThat(
                readJumps(),
            ).containsExactly(StoredJump(formatDay(12), "en/mh-2", formatDay(10), 200, false, 5000, false))

            sync.cards(card("en/mh-1"))

            server.assertRight()
            assertThat(readTotals()).isEqualTo(totals)
            assertThat(readJumps()).isEqualTo(jumps)
        }

        @Test
        fun `a removal that is refused marks nothing`() {
            sync.prices(formatDay(10), price("en/mh-1", 100), price("en/mh-2", 200))
            server.assertRight()
            val work = readWork()
            val totals = readTotals()

            val refused = sync.deliver("/ingest/cards?allowRemovals=1", listOf(removed("en/mh-1"), removed("en/mh-2")))

            assertThat(refused.status).isEqualTo(422)
            assertThat(refused["code"].asString()).isEqualTo("too_many_removals")
            assertThat(readWork()).isEqualTo(work)
            assertThat(readTotals()).isEqualTo(totals)

            server.assertRight()
        }

        // With a server of its own, as the hourly look at the days would disturb the shared one.
        @Test
        fun `a delivery with nothing new marks nothing, and another lowest offer changes no totals`() {
            Server().use { own ->
                val sync = own.sync()
                deliverCards(sync)
                sync.prices(formatDay(10), price("en/mh-1", 100, low = 50), price("en/mh-2", 200))
                sync.prices(formatDay(11), price("en/mh-1", 110, low = 50))
                own.assertRight()
                val work = readWork(own)
                val totals = readTotals(of = own)

                assertThat(
                    sync.prices(formatDay(10), price("en/mh-1", 100, low = 50), price("en/mh-2", 200)).counts(),
                ).containsExactly(0, 0, 2, 0)
                sync.cards(card("en/mh-1"), card("en/mh-2", more = arrayOf("name" to "Pebblit of the moss")))
                sync.cards(removed("en/mh-5"))
                sync.cards(card("en/mh-5"))
                own.settled()

                assertThat(readWork(own)).isEqualTo(work)

                sync.prices(formatDay(10), price("en/mh-1", 100, low = 1))

                own.assertRight()
                assertThat(readTotals(of = own)).isEqualTo(totals)
                assertThat(readWork(own).map { it[1] }).containsExactly(work[0][1] as Long + 1, work[1][1] as Long + 1)
            }
        }
    }

    @Nested
    inner class WorkingItOut {

        @Test
        fun `whatever is wrong or missing is made right again`() {
            sync.prices(formatDay(10), price("en/mh-1", 100), price("ja/mh-1", 100))
            sync.prices(formatDay(11), price("en/mh-1", 2000), price("ja/mh-1", 90))
            sync.prices(formatDay(12), price("en/mh-1", 2100), price("ja/mh-1", 95))
            sync.prices(formatDay(13), price("en/mh-1", 2200))
            server.assertRight()
            val totals = readTotals()
            val jumps = readJumps()
            val jdbc = server.jdbcTemplate

            jdbc.update("UPDATE price_day SET value = 1, rose = 9, day_before = NULL WHERE day = ?", toEpochDay(12))
            jdbc.update("DELETE FROM price_day WHERE day = ?", toEpochDay(11))
            jdbc.update("DELETE FROM price_day_work WHERE day IN (?, ?)", toEpochDay(10), toEpochDay(11))
            jdbc.update("DELETE FROM price_jump")
            jdbc.update(
                "INSERT INTO price_jump VALUES (?, 1, ?, 1, ?, 1000, ?)",
                toEpochDay(13),
                toEpochDay(12),
                false,
                false,
            )

            server.bean<PriceDayService>().check(rounds = 1)

            server.assertRight()
            assertThat(readTotals()).isEqualTo(totals)
            assertThat(readJumps()).isEqualTo(jumps)

            // As after an older version: prices that nobody has marked, and nothing worked out.
            for (table in listOf("price_day", "price_jump", "price_day_work")) jdbc.update("DELETE FROM $table")

            server.bean<PriceDayService>().check()

            server.assertRight()
            assertThat(readTotals()).isEqualTo(totals)
            assertThat(readJumps()).isEqualTo(jumps)
        }

        @Test
        fun `each look takes the days that were worked out longest ago, a 24th of them`() {
            Server().use { own ->
                val sync = own.sync()
                deliverCards(sync)
                for (number in 1..30) {
                    sync.prices(
                        LocalDate.parse("2030-05-01").plusDays(number.toLong()).toString(),
                        price(
                            "en/mh-1",
                            100L + number,
                        ),
                    )
                }
                own.assertRight()
                val days =
                    own.jdbcTemplate.queryForList(
                        "SELECT day FROM price_day_work ORDER BY day",
                        Long::class.java,
                    )
                assertThat(days).hasSize(30)
                own.jdbcTemplate.update("UPDATE price_day_work SET done_at = 1 WHERE day IN (?, ?)", days[17], days[25])

                fun findWorkedOutAt(time: Long) =
                    own.jdbcTemplate.queryForList(
                        "SELECT day FROM price_day_work WHERE done_at = ? ORDER BY day",
                        Long::class.java,
                        time,
                    )

                own.clock.forward(Duration.ofHours(1))
                own.bean<PriceDayService>().check()
                own.settled()
                assertThat(findWorkedOutAt(own.clock.millis())).containsExactly(days[17], days[25])

                own.clock.forward(Duration.ofHours(1))
                own.bean<PriceDayService>().check()
                own.settled()
                assertThat(findWorkedOutAt(own.clock.millis())).containsExactly(days[0], days[1])
                own.assertRight()
            }
        }

        @Test
        fun `goes on where it stopped when the server starts again`() {
            val own =
                Server(
                    prepare = { database ->
                        Flyway
                            .configure()
                            .dataSource(database)
                            .load()
                            .migrate()
                        val jdbc = JdbcTemplate(database)
                        jdbc.update(
                            "INSERT INTO card_set VALUES (?, ?, ?, ?, ?, ?)",
                            "en/mh",
                            "en",
                            """{"id":"en/mh","name":"Moss Hollow"}""",
                            false,
                            1,
                            0,
                        )
                        jdbc.update(
                            "INSERT INTO card (id, set_id, language, position, body, details, removed, rev, " +
                                "updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                            "en/mh-1",
                            "en/mh",
                            "en",
                            1,
                            """{"id":"en/mh-1","set":"en/mh","name":"Pebblit","number":"1"}""",
                            "{}",
                            false,
                            1,
                            0,
                        )
                        jdbc.update(
                            "INSERT INTO price_series (id, card_id, language, version, source, currency, day, " +
                                "market, low, rev) " +
                                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)",
                            1,
                            "en/mh-1",
                            "en",
                            "normal",
                            "cardmarket",
                            "EUR",
                            toEpochDay(12),
                            3000,
                            1,
                        )
                        jdbc.update(
                            "INSERT INTO price_source (source, currency, day) VALUES (?, ?, ?)",
                            "cardmarket",
                            "EUR",
                            toEpochDay(12),
                        )
                        for ((number, amount) in listOf(10 to 100, 11 to 200, 12 to 3000)) {
                            jdbc.update(
                                "INSERT INTO price_point (series_id, day, market, low) VALUES (?, ?, ?, NULL)",
                                1,
                                toEpochDay(number),
                                amount,
                            )
                        }
                        // The first day was done, the second was marked and not done, and nobody said anything
                        // about the third.
                        jdbc.update(
                            "INSERT INTO price_day VALUES (?, ?, ?, ?, 1, 100, NULL, 0, 0, 0, 0)",
                            "cardmarket",
                            "EUR",
                            toEpochDay(10),
                            "en",
                        )
                        jdbc.update("INSERT INTO price_day_work VALUES (?, ?, ?, 1, 5)", toEpochDay(10), false, false)
                        jdbc.update("INSERT INTO price_day_work VALUES (?, ?, ?, 1, 0)", toEpochDay(11), true, true)
                    },
                )
            own.use {
                own.assertRight()
                assertThat(readTotals(of = own)).containsExactly(
                    StoredTotal(formatDay(10), "en", 1, 100, null, 0, 0, 0, 0),
                    StoredTotal(formatDay(11), "en", 1, 200, formatDay(10), 1, 1, 0, 100),
                    StoredTotal(formatDay(12), "en", 1, 3000, formatDay(11), 1, 1, 0, 2800),
                )
                assertThat(
                    readJumps(of = own),
                ).containsExactly(StoredJump(formatDay(12), "en/mh-1", formatDay(11), 200, false, 3000, false))
            }
        }

        @Test
        fun `the phones hear nothing of the days being worked out`() {
            sync.prices(formatDay(10), price("en/mh-1", 100))
            sync.prices(formatDay(11), price("en/mh-1", 2000))
            server.assertRight()
            val phone = server.signedIn("reader")
            val cursor = phone.get("/changes/prices")["cursor"].asString()

            fun readFeeds() =
                server.jdbcTemplate
                    .queryForList("SELECT * FROM feed ORDER BY name")
                    .map { it.toString() }
            val before = readFeeds()
            for (table in listOf(
                "price_day",
                "price_jump",
                "price_day_work",
            )) {
                server.jdbcTemplate.update("DELETE FROM $table")
            }

            server.bean<PriceDayService>().check(rounds = 1)

            server.assertRight()
            assertThat(readFeeds()).isEqualTo(before)

            val changes = phone.get("/changes/prices?cursor=$cursor")
            assertThat(changes["prices"].size()).isZero()
            assertThat(changes["cursor"].asString()).isEqualTo(cursor)
        }
    }

    private companion object {

        val CARDS = (1..5).map { "en/mh-$it" } + (1..2).map { "ja/mh-$it" }

        /** Some far apart, so that there are jumps among them. */
        val AMOUNTS = listOf(0L, 40L, 50L, 100L, 120L, 499L, 500L, 900L, 5000L, 5000L, 2_000_000_000L)
    }
}
