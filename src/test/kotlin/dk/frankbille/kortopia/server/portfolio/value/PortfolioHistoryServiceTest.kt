package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.portfolio.Day
import dk.frankbille.kortopia.server.portfolio.NOT_GRADED
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.altered
import dk.frankbille.kortopia.server.portfolio.at
import dk.frankbille.kortopia.server.portfolio.change
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.daily
import dk.frankbille.kortopia.server.portfolio.does
import dk.frankbille.kortopia.server.portfolio.entry
import dk.frankbille.kortopia.server.portfolio.first
import dk.frankbille.kortopia.server.portfolio.gone
import dk.frankbille.kortopia.server.portfolio.graded
import dk.frankbille.kortopia.server.portfolio.have
import dk.frankbille.kortopia.server.portfolio.june
import dk.frankbille.kortopia.server.portfolio.newId
import dk.frankbille.kortopia.server.portfolio.news
import dk.frankbille.kortopia.server.portfolio.recalculate
import dk.frankbille.kortopia.server.portfolio.restore
import dk.frankbille.kortopia.server.portfolio.time
import dk.frankbille.kortopia.server.portfolio.withCards
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.TreeMap
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.random.Random

/** What the numbers of a day are. Today is 2030-06-15. */
class PortfolioHistoryServiceTest {

    private val server = Server.shared

    private lateinit var sync: Client

    private lateinit var phone: Phone

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.withCards()
        phone = Phone(server.signedIn("anna"))
    }

    private fun news(cursor: String? = null) = server.news(phone.client, cursor)

    private fun days() = news().june

    private fun deliver(
        day: Int,
        vararg lines: Any,
    ) = sync.prices(june(day), *lines)

    private fun one(
        amount: Long?,
        low: Long? = null,
    ) = price("en/moss-1", amount, low = low)

    private fun two(amount: Long?) = price("en/moss-2", amount)

    @Nested
    inner class Numbers {

        @Test
        fun `a day has a value, and the change since the day before is split into prices and cards`() {
            deliver(11, one(100), two(30))
            deliver(12, one(150), two(30))
            deliver(13, one(150), two(30))
            deliver(14, one(170), two(40))
            phone.does(
                have(at(11)),
                have(at(11), card = 1),
                have(at(13), card = 2),
                have(at(14), card = 2),
                have(at(11), card = 3),
            )

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    11 to first(200, copies = 3, unpriced = 1),
                    12 to Day(300, copies = 3, unpriced = 1, fromPrices = 100),
                    13 to Day(330, copies = 4, unpriced = 1, fromCards = 30),
                    // 2 x 20 and 1 x 10 from prices, and one more copy at 40
                    14 to Day(420, copies = 5, unpriced = 1, fromPrices = 50, fromCards = 40),
                ),
            )
        }

        @Test
        fun `a card sent late corrects the days from when it was added, and no others are sent again`() {
            sync.daily(10, 11, 12, 13, 14, 15)
            phone.does(have(at(10)))
            val before = news()
            assertThat(before.june.keys).containsExactlyInAnyOrder(10, 11, 12, 13, 14, 15)

            phone.does(have(at(12)))

            val news = news(before.cursor)
            assertThat(news.june).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to Day(200, 2, fromCards = 100), 13 to Day(200, 2), 14 to Day(200, 2), 15 to Day(200, 2)),
            )
            assertThat(days()[10]).isEqualTo(first(100))
            assertThat(days()[11]).isEqualTo(Day(100))
        }

        @Test
        fun `prices delivered again correct their day, and the same again tells nothing`() {
            sync.daily(13, 14, 15)
            phone.does(have(at(13)))
            var cursor = news().cursor

            deliver(14, one(120))

            val corrected = news(cursor)
            assertThat(corrected.june).containsExactlyInAnyOrderEntriesOf(
                mapOf(14 to Day(120, fromPrices = 20), 15 to Day(100, fromPrices = -20)),
            )
            cursor = corrected.cursor

            deliver(14, one(120))

            val again = news(cursor)
            assertThat(again.days).isEmpty()
            assertThat(again.cursor).isEqualTo(cursor)
        }

        @Test
        fun `an earlier day delivered later corrects that day and those that used an older price`() {
            sync.daily(12)
            sync.daily(15, market = 200)
            phone.does(have(at(12)))
            val cursor = news().cursor

            deliver(13, one(130))

            assertThat(news(cursor).june).containsExactlyInAnyOrderEntriesOf(
                mapOf(13 to Day(130, fromPrices = 30), 14 to Day(130, older = 1), 15 to Day(200, fromPrices = 70)),
            )
        }

        @Test
        fun `an earlier day than the first is added in front`() {
            sync.daily(14, 15)
            phone.does(have(at(10)))
            assertThat(days().keys).containsExactlyInAnyOrder(14, 15)

            deliver(12, one(80))

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to first(80), 13 to Day(80, older = 1), 14 to Day(100, fromPrices = 20), 15 to Day(100)),
            )
        }

        @Test
        fun `days without a delivery are filled in when a later day comes`() {
            sync.daily(10)
            phone.does(have(at(10)))
            assertThat(days().keys).containsExactly(10)

            sync.daily(14, market = 150)

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    10 to first(100),
                    11 to Day(100, older = 1),
                    12 to Day(100, older = 1),
                    13 to Day(100, older = 1),
                    14 to Day(150, fromPrices = 50),
                ),
            )
        }

        @Test
        fun `a card that is missing from a day keeps its last price, until a line says that there is none`() {
            deliver(11, one(100), two(30))
            deliver(12, one(110))
            deliver(13, one(110), two(null))
            deliver(14, one(110))
            deliver(15, one(110), two(50))
            phone.does(have(at(11)), have(at(11), card = 2))

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    11 to first(130, 2),
                    12 to Day(140, 2, older = 1, fromPrices = 10),
                    13 to Day(110, 2, unpriced = 1, fromCards = -30),
                    14 to Day(110, 2, unpriced = 1),
                    15 to Day(160, 2, fromCards = 50),
                ),
            )
        }

        @Test
        fun `a first price comes from the cards, and a card without market is worth its low`() {
            deliver(12, one(100))
            deliver(13, one(120), price("en/moss-2", null, low = 7))
            deliver(14, one(null, low = 90), price("en/moss-2", 10, low = 7))
            phone.does(have(at(12)), have(at(12), card = 2))

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    12 to first(100, 2, unpriced = 1),
                    13 to Day(127, 2, fromPrices = 20, fromCards = 7),
                    14 to Day(100, 2, fromPrices = -27),
                ),
            )
        }

        @Test
        fun `a portfolio where nothing ever had a price has no days, and neither has an empty one`() {
            assertThat(news().days).isEmpty()

            deliver(14, one(100))
            phone.does(have(at(12), card = 2))
            deliver(15, one(100))

            assertThat(news().days).isEmpty()
        }

        @Test
        fun `the days begin when a copy first had a price, not when it was added`() {
            sync.daily(13, 14)
            phone.does(have(at(2)))

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(mapOf(13 to first(100), 14 to Day(100)))
        }

        @Test
        fun `an emptied portfolio goes on with value 0`() {
            sync.daily(12, 13, 14)
            val add = have(at(12))
            phone.does(add)
            phone.does(gone(add.copyId, at(13)))

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to first(100), 13 to Day(0, 0, fromCards = -100), 14 to Day(0, 0)),
            )

            sync.daily(15)

            assertThat(days()[15]).isEqualTo(Day(0, 0))
        }

        @Test
        fun `a day that was given out stays, also when it turns out that nothing was there`() {
            sync.daily(12, 13)
            val add = have(at(12))
            phone.does(add)
            val cursor = news().cursor

            phone.does(gone(add.copyId, at(1)))

            assertThat(news(cursor).june).containsExactlyInAnyOrderEntriesOf(mapOf(12 to first(0, 0), 13 to Day(0, 0)))
        }

        @Test
        fun `a copy that was added and removed on the same day never counts`() {
            sync.daily(12, 13, 14)
            val brief = have(at(13, "08:00:00"))
            phone.does(brief, gone(brief.copyId, at(13, "09:00:00")))
            assertThat(news().days).isEmpty()

            phone.does(have(at(12), card = 1))

            assertThat(days())
                .containsExactlyInAnyOrderEntriesOf(mapOf(12 to first(100), 13 to Day(100), 14 to Day(100)))
        }

        @Test
        fun `a removed copy counts until the day before, and a restored one as if it was never removed`() {
            sync.daily(12, 13, 14)
            val add = have(at(12))
            phone.does(add, have(at(12)))
            phone.does(gone(add.copyId, at(13)))
            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to first(200, 2), 13 to Day(100, 1, fromCards = -100), 14 to Day(100, 1)),
            )

            phone.does(restore(add.copyId))

            assertThat(days())
                .containsExactlyInAnyOrderEntriesOf(mapOf(12 to first(200, 2), 13 to Day(200, 2), 14 to Day(200, 2)))
        }

        @Test
        fun `a day begins and ends at midnight in Central Europe, in summer`() {
            sync.daily(13, 14, 15)

            phone.does(have(time("2030-06-14T21:59:59Z")), have(time("2030-06-14T22:00:00Z")))

            assertThat(days())
                .containsExactlyInAnyOrderEntriesOf(mapOf(14 to first(100), 15 to Day(200, 2, fromCards = 100)))
        }

        @Test
        fun `a day begins and ends at midnight in Central Europe, in winter`() {
            for (day in listOf("2030-01-09", "2030-01-10", "2030-01-11")) sync.prices(day, one(100))

            phone.does(have(time("2030-01-10T22:59:59Z")), have(time("2030-01-10T23:00:00Z")))

            assertThat(news().byName).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    "cardmarket EUR 2030-01-10" to first(100),
                    "cardmarket EUR 2030-01-11" to Day(200, 2, fromCards = 100),
                ),
            )
        }

        @Test
        fun `a time in the future counts as now`() {
            sync.daily(14, 15, 16)
            val add = have(time("2030-07-01T10:00:00Z"))

            phone.does(add)

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(mapOf(15 to first(100), 16 to Day(100)))

            phone.does(gone(add.copyId, time("2030-07-01T10:00:00Z")))

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(mapOf(15 to first(0, 0), 16 to Day(0, 0)))
        }

        @Test
        fun `sources and currencies are never added together, and each ends at its own newest day`() {
            sync.daily(12, 13, 14, 15)
            sync.prices(june(12), one(900), source = "tcgplayer", currency = "USD")
            sync.prices(june(13), one(950), source = "tcgplayer", currency = "USD")
            sync.prices(june(14), one(800), currency = "USD")

            phone.does(have(at(12)))

            assertThat(news().byName).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    "cardmarket EUR ${june(12)}" to first(100),
                    "cardmarket EUR ${june(13)}" to Day(100),
                    "cardmarket EUR ${june(14)}" to Day(100),
                    "cardmarket EUR ${june(15)}" to Day(100),
                    "cardmarket USD ${june(14)}" to first(800),
                    "tcgplayer USD ${june(12)}" to first(900),
                    "tcgplayer USD ${june(13)}" to Day(950, fromPrices = 50),
                ),
            )
        }

        @Test
        fun `an imported portfolio counts from when its cards were added`() {
            sync.daily(10, 11, 12, 13)

            val answer =
                phone.client.post(
                    "/portfolio/import",
                    mapOf("entries" to listOf(entry(quantity = 3) + ("addedAt" to at(11)))),
                )
            assertThat(answer["added"].asInt()).isEqualTo(3)

            assertThat(days())
                .containsExactlyInAnyOrderEntriesOf(mapOf(11 to first(300, 3), 12 to Day(300, 3), 13 to Day(300, 3)))
        }
    }

    @Nested
    inner class ChangedCopies {

        private fun versions(vararg days: Int) =
            days.forEach {
                sync.prices(
                    june(it),
                    price("en/moss-1", 100),
                    price("en/moss-1", 300, version = "reverse"),
                    price("en/moss-1", 700, version = "holo"),
                )
            }

        private fun values() = days().toSortedMap().values.map { it.value }

        @Test
        fun `a changed version counts from when it was changed on the phone`() {
            versions(10, 11, 12, 13, 14, 15)
            val add = have(at(10))
            phone.does(add)

            phone.does(altered(add.copyId, at(13), version = "reverse"))

            assertThat(days()[12]).isEqualTo(Day(100))
            assertThat(days()[13]).isEqualTo(Day(300, fromCards = 200))
            assertThat(values()).containsExactly(100, 100, 100, 300, 300, 300)
        }

        @Test
        fun `a change without a time counts from when it arrives`() {
            versions(13, 14, 15)
            val add = have(at(13))
            phone.does(add)

            phone.does(altered(add.copyId, null, version = "reverse"))

            assertThat(values()).containsExactly(100, 100, 300)
        }

        @Test
        fun `of two changes on a day the last one counts`() {
            versions(12, 13, 14)
            val there = have(at(12))
            val back = have(at(12))
            phone.does(there, back)

            phone.does(
                altered(there.copyId, at(13, "08:00:00"), version = "reverse"),
                altered(back.copyId, at(13, "08:00:00"), version = "reverse"),
            )
            phone.does(
                altered(there.copyId, at(13, "09:00:00"), version = "holo"),
                altered(back.copyId, at(13, "09:00:00"), version = "normal"),
            )

            assertThat(values()).containsExactly(200, 800, 800)
        }

        @Test
        fun `changes on several days each count from their own day, also in the request that adds the copy`() {
            versions(10, 11, 12, 13, 14)
            val add = have(at(10))

            phone.does(
                add,
                altered(add.copyId, at(11), version = "reverse"),
                altered(add.copyId, at(13), version = "holo"),
            )

            assertThat(values()).containsExactly(100, 300, 300, 700, 700)
        }

        @Test
        fun `an older change that arrives last can't count from before the one it replaces`() {
            versions(10, 11, 12, 13, 14)
            val add = have(at(10))
            phone.does(add)
            val tablet = Phone(server.signedIn("anna", "two"))
            phone.does(altered(add.copyId, at(13), version = "reverse"))

            tablet.does(altered(add.copyId, at(11), version = "holo"))

            assertThat(values()).containsExactly(100, 100, 100, 700, 700)
        }

        @Test
        fun `a change can't count from before the copy was added`() {
            versions(10, 11, 12, 13)
            val add = have(at(12))
            phone.does(add)

            phone.does(altered(add.copyId, at(10), version = "reverse"))

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(mapOf(12 to first(300), 13 to Day(300)))
        }

        @Test
        fun `a change that changes nothing is not remembered and tells nothing`() {
            sync.daily(12, 13)
            val add = have(at(12), condition = "mint")
            phone.does(add)
            val cursor = news().cursor

            phone.does(altered(add.copyId, at(13), version = "normal", condition = "mint"))

            assertThat(news(cursor).cursor).isEqualTo(cursor)
            assertThat(past()).isEmpty()
        }

        @Test
        fun `a changed condition counts from the day it was changed, and is a change of cards`() {
            sync.daily(12, 13, 14)
            val add = have(at(12), condition = "mint")
            phone.does(add)

            phone.does(altered(add.copyId, at(13), condition = "played"))

            assertThat(past()).containsExactly(listOf(add.copyId, at(13), "normal", "mint"))
            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to first(100), 13 to Day(40, fromCards = -60), 14 to Day(40)),
            )
        }

        @Test
        fun `a changed condition with the same share is remembered, and changes no day`() {
            sync.daily(12, 13, 14)
            val add = have(at(12))
            phone.does(add)
            val cursor = news().cursor

            phone.does(altered(add.copyId, at(13), condition = "near-mint"))

            assertThat(past()).containsExactly(listOf(add.copyId, at(13), "normal", ""))
            val news = news(cursor)
            assertThat(news.days).isEmpty()
            assertThat(news.cursor).isEqualTo(cursor)
        }

        @Test
        fun `a change of price on the day of a new condition comes from prices when the share is the same`() {
            sync.daily(12)
            sync.daily(13, market = 150)
            val same = have(at(12), condition = "mint")
            val worn = have(at(12), condition = "mint")
            phone.does(same, worn)

            phone.does(
                altered(same.copyId, at(13), condition = "near-mint"),
                altered(worn.copyId, at(13), condition = "played"),
            )

            // One went from 100 to 150 as prices did. The other is another copy to the price: from 100 to 40% of 150.
            assertThat(days()[13]).isEqualTo(Day(210, 2, fromPrices = 50, fromCards = -40))
        }

        private fun past() =
            server.jdbcTemplate.query(
                "SELECT copy_id, until_at, version, condition FROM portfolio_copy_past ORDER BY until_at",
            ) { rs, _ ->
                listOf(rs.getString(1), rs.getLong(2), rs.getString(3), rs.getString(4))
            }
    }

    @Nested
    inner class Conditions {

        @Test
        fun `each copy of a card has the share of its own condition, and one that isn't set the price as it is`() {
            deliver(14, one(1000))
            deliver(15, one(2000))
            val conditions = listOf(null, "mint", "near-mint", "excellent", "good", "light-played", "played", "poor")
            phone.does(*conditions.map { have(at(14), condition = it) }.toTypedArray())

            // 1000 + 1000 + 1000 + 900 + 750 + 550 + 400 + 300, and all of it twice as dear the next day
            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(14 to first(5900, 8), 15 to Day(11_800, 8, fromPrices = 5900)),
            )
        }

        @Test
        fun `each copy is rounded up by itself, so that nothing with a price is worth nothing`() {
            deliver(12, one(1))
            deliver(13, one(1250))
            deliver(14, one(1251))
            deliver(15, one(0))
            phone.does(have(at(12), condition = "good"), have(at(12), condition = "good"))

            // 0.75, 937.5, 938.25 and 0
            assertThat(days().mapValues { it.value.value })
                .containsExactlyInAnyOrderEntriesOf(mapOf(12 to 2L, 13 to 1876L, 14 to 1878L, 15 to 0L))
        }

        @Test
        fun `a high price is not too much to work with`() {
            deliver(15, one(100_000_000))
            phone.does(have(at(15), condition = "excellent"))

            assertThat(days()[15]).isEqualTo(first(90_000_000))
        }

        @Test
        fun `the lowest offer is the same for every condition, and a copy without a price stays without`() {
            deliver(14, one(null, low = 80), two(null))
            deliver(15, one(100, low = 80), two(null))
            phone.does(
                have(at(14), condition = "poor"),
                have(at(14)),
                have(at(14), card = 2, condition = "poor"),
                have(at(14), card = 3, condition = "good"),
            )

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    14 to first(160, 4, unpriced = 2),
                    // 30 + 100
                    15 to Day(130, 4, unpriced = 2, fromPrices = -30),
                ),
            )
        }

        @Test
        fun `a condition that is taken away again gives the price as it is from that day`() {
            sync.daily(12, 13, 14, 15)
            val add = have(at(12))
            phone.does(add)

            phone.does(
                altered(add.copyId, at(13), condition = "poor"),
                altered(add.copyId, at(15), condition = ""),
            )

            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    12 to first(100),
                    13 to Day(30, fromCards = -70),
                    14 to Day(30),
                    15 to Day(100, fromCards = 70),
                ),
            )
        }

        @Test
        fun `prices are given out as they were delivered`() {
            deliver(15, one(1250, low = 40))
            phone.does(have(at(15), condition = "good"))
            server.settled()

            val prices = phone.client.get("/cards/en/moss-1/prices")["prices"].single()

            assertThat(prices.get("market").asInt()).isEqualTo(1250)
            assertThat(prices.get("low").asInt()).isEqualTo(40)
        }
    }

    @Nested
    inner class Gradings {

        private fun past() =
            server.jdbcTemplate.query(
                "SELECT condition, grading_company, grading_grade FROM portfolio_copy_past ORDER BY until_at",
            ) { rs, _ ->
                listOf(rs.getString(1), rs.getString(2), rs.getString(3))
            }

        @Test
        fun `a graded copy is worth the whole price, whatever its condition, and without a market the low`() {
            deliver(14, one(1000))
            deliver(15, one(null, low = 80))

            phone.does(have(at(14), condition = "poor", grading = graded()))

            assertThat(days())
                .containsExactlyInAnyOrderEntriesOf(mapOf(14 to first(1000), 15 to Day(80, fromPrices = -920)))
        }

        @Test
        fun `a grading that is set later counts from that day, and the days before keep the condition's share`() {
            sync.daily(12, 13, 14, 15)
            val add = have(at(12), condition = "poor")
            phone.does(add)

            phone.does(altered(add.copyId, at(14), grading = graded()))

            assertThat(past()).containsExactly(listOf("poor", null, null))
            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to first(30), 13 to Day(30), 14 to Day(100, fromCards = 70), 15 to Day(100)),
            )
        }

        @Test
        fun `a grading that is taken away gives the condition's share again from that day`() {
            sync.daily(12, 13, 14, 15)
            val add = have(at(12), condition = "poor", grading = graded())
            phone.does(add)

            phone.does(altered(add.copyId, at(14), grading = NOT_GRADED))

            assertThat(past()).containsExactly(listOf("poor", "psa", "9"))
            assertThat(days()).containsExactlyInAnyOrderEntriesOf(
                mapOf(12 to first(100), 13 to Day(100), 14 to Day(30, fromCards = -70), 15 to Day(30)),
            )
        }

        @Test
        fun `a change of the condition or the grade of a graded copy changes no day`() {
            sync.daily(12, 13, 14)
            val add = have(at(12), condition = "mint", grading = graded())
            phone.does(add)
            val cursor = news().cursor

            phone.does(altered(add.copyId, at(13), condition = "poor"))
            phone.does(altered(add.copyId, at(14), grading = graded("cgc", "1")))

            assertThat(past()).containsExactly(listOf("mint", "psa", "9"), listOf("poor", "psa", "9"))
            val news = news(cursor)
            assertThat(news.days).isEmpty()
            assertThat(news.cursor).isEqualTo(cursor)
        }

        @Test
        fun `a change of only the number is not remembered and tells nothing about the days`() {
            sync.daily(12, 13, 14)
            val add = have(at(12), grading = graded())
            phone.does(add)
            val cursor = news().cursor

            phone.does(altered(add.copyId, at(13), grading = graded(number = "00000001")))
            phone.does(altered(add.copyId, at(14), grading = graded(number = "00000002")))

            assertThat(past()).isEmpty()
            val news = news(cursor)
            assertThat(news.days).isEmpty()
            assertThat(news.cursor).isEqualTo(cursor)
        }
    }

    @Nested
    inner class AgainstACalculationOfItsOwn {

        private fun phone(
            user: String = "anna",
            device: String = "one",
        ) = Phone(server.signedIn(user, device))

        private fun news(
            phone: Phone,
            cursor: String? = null,
            limit: Int? = null,
        ) = server.news(phone.client, cursor, limit)

        // Written here once more, so that the calculation has nothing from the server.
        private val shares =
            mapOf(
                "" to 100,
                "mint" to 100,
                "near-mint" to 100,
                "excellent" to 90,
                "good" to 75,
                "light-played" to 55,
                "played" to 40,
                "poor" to 30,
            )

        // Against a calculation of its own ----------------------------------------------------------------------------

        private fun day(time: Long): LocalDate =
            Instant.ofEpochMilli(time).atZone(ZoneId.of("Europe/Berlin")).toLocalDate()

        /** One day after the other, as simple as it can be said. */
        private fun calculate(
            model: Model,
            from: LocalDate,
        ): Map<LocalDate, Day> {
            fun held(on: LocalDate): Map<Held, Int> =
                model.copies
                    .filter { copy -> day(copy.addedAt) <= on && copy.removedAt.let { it == null || day(it) > on } }
                    .groupingBy { copy ->
                        val was = copy.before.firstOrNull { day(it.first) > on }?.second ?: copy.state
                        // A grade says how good the card is, so the condition doesn't count then.
                        val share = if (was.grading == null) shares.getValue(was.condition) else 100
                        Held(copy.card to was.version, share)
                    }.eachCount()

            fun amount(
                held: Held,
                on: LocalDate,
            ): Long? {
                val price = model.prices[held.series]?.floorEntry(on)?.value ?: return null
                return if (price.isLow) price.amount else ceil(price.amount * held.share / 100.0).toLong()
            }

            val newest = model.newest ?: return emptyMap()
            return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= newest }.associateWith { on ->
                val yesterday = on.minusDays(1)
                val now = held(on)
                val then = held(yesterday)
                var value = 0L
                var unpriced = 0
                var older = 0
                var fromPrices = 0L
                for ((key, count) in now) {
                    val worth = amount(key, on)
                    if (worth == null) {
                        unpriced += count
                        continue
                    }
                    value += count * worth
                    if (on !in model.prices.getValue(key.series)) older += count
                    amount(key, yesterday)?.let { fromPrices += minOf(count, then[key] ?: 0) * (worth - it) }
                }
                val valueThen = then.entries.sumOf { (key, count) -> count * (amount(key, yesterday) ?: 0) }
                Day(value, now.values.sum(), unpriced, older, fromPrices, value - valueThen - fromPrices)
            }
        }

        private fun compare(
            model: Model,
            days: Map<String, Day>,
            step: Int,
        ) {
            val given = days.mapKeys { LocalDate.parse(it.key.substringAfterLast(' ')) }.toSortedMap()
            // Far enough back to have every day there is.
            val all = calculate(model, LocalDate.parse("2030-05-01"))
            val firstPriced = all.entries.firstOrNull { it.value.copies > it.value.unpriced }?.key
            if (given.isEmpty()) {
                assertThat(firstPriced).describedAs("step $step: there are days with a price").isNull()
                return
            }
            // The server may begin earlier: a day that was given out stays.
            val begin = given.firstKey()
            if (firstPriced != null) {
                assertThat(begin).describedAs("step $step: first day").isBeforeOrEqualTo(firstPriced)
            }
            val expected =
                all.filterKeys { it >= begin }.mapValues { (on, it) ->
                    if (on == begin) {
                        it.copy(fromPrices = null, fromCards = null)
                    } else {
                        it
                    }
                }
            assertThat(given).describedAs("step $step").containsExactlyInAnyOrderEntriesOf(expected)
        }

        @Test
        fun `days worked out bit by bit are the same as a calculation of its own`() {
            val random = Random(2030)
            val model = Model()
            val anna = phone()
            val now = server.clock.millis()
            val start = LocalDate.parse("2030-05-24")
            val tomorrow = LocalDate.parse("2030-06-16")
            var cursor: String? = null
            val kept = HashMap<String, Day>()

            val gradings = listOf(null, null, graded(), graded("tag", "10"))

            fun anyState() =
                State(listOf("normal", "reverse").random(random), shares.keys.random(random), gradings.random(random))

            fun moment() = now - random.nextLong(-86_400_000L, 22 * 86_400_000L)

            fun deliver(step: Int) {
                val frontier = minOf(tomorrow, start.plusDays(step / 12L))
                val on =
                    if (random.nextInt(3) == 0) {
                        frontier
                    } else {
                        start.plusDays(random.nextLong(0, frontier.toEpochDay() - start.toEpochDay() + 1))
                    }
                val series =
                    listOf(
                        1 to "normal",
                        1 to "reverse",
                        2 to "normal",
                        2 to "reverse",
                    ).shuffled(random).take(random.nextInt(1, 5))
                val lines =
                    series.map { (card, version) ->
                        val old = model.prices[card to version]?.get(on)
                        val new =
                            when (random.nextInt(10)) {
                                0 -> null

                                1, 2 -> old

                                // Now and then only the lowest offer.
                                else -> Price(random.nextLong(0, 1000), isLow = random.nextInt(8) == 0)
                            }
                        model.prices.getOrPut(card to version) { TreeMap() }[on] = new
                        price(
                            "en/moss-$card",
                            new?.takeUnless { it.isLow }?.amount,
                            version = version,
                            low = new?.takeIf { it.isLow }?.amount,
                        )
                    }
                model.newest = maxOf(on, model.newest ?: on)
                sync.prices(on.toString(), *lines.toTypedArray())
            }

            fun change() {
                val kind = if (model.copies.isEmpty()) 0 else random.nextInt(10)
                val copy = model.copies.randomOrNull(random)
                when {
                    kind < 4 -> {
                        val at = moment()
                        val added = Copy(newId(), random.nextInt(1, 3), minOf(at, now), anyState())
                        model.copies += added
                        val (version, condition, grading) = added.state
                        anna.does(have(at, added.card, version, added.id, condition, grading))
                    }

                    kind < 6 -> {
                        val at = moment()
                        if (copy!!.removedAt == null) copy.removedAt = minOf(at, now)
                        anna.does(gone(copy.id, at))
                    }

                    kind < 7 -> {
                        copy!!.removedAt = null
                        anna.does(restore(copy.id))
                    }

                    else -> {
                        val at = if (random.nextInt(4) == 0) null else moment()
                        val state = anyState()
                        if (state != copy!!.state) {
                            val from = maxOf(minOf(at ?: now, now), copy.before.lastOrNull()?.first ?: copy.addedAt)
                            copy.before += from to copy.state
                            copy.state = state
                        }
                        val grading = state.grading ?: NOT_GRADED
                        anna.does(altered(copy.id, at, state.version, state.condition, grading))
                    }
                }
            }

            fun check(step: Int) {
                val news = news(anna, cursor)
                cursor = news.cursor
                kept.putAll(news.byName)
                val days = news(anna).byName
                // What came bit by bit through the cursor is all there is: no day is missing, and none has gone.
                assertThat(kept).describedAs("step $step").isEqualTo(days)
                compare(model, days, step)
            }

            for (step in 1..300) {
                if (random.nextInt(10) < 3) deliver(step) else change()
                if (step % 20 == 0 || random.nextInt(25) == 0) check(step)
            }
            check(300)
            assertThat(kept.size).isGreaterThan(14)

            server.recalculate()

            val after = news(anna, cursor)
            assertThat(after.days).isEmpty()
            assertThat(after.cursor).isEqualTo(cursor)
        }

        @Test
        fun `changes and deliveries at the same time give the same days as working everything out again`() {
            val writers = 4
            val rounds = 12
            sync.daily(1)
            val pool = Executors.newFixedThreadPool(writers + 1)
            try {
                val writing =
                    List(writers) { number ->
                        val phone = phone(device = "writer$number")
                        pool.submit {
                            val random = Random(number)
                            repeat(rounds) {
                                val day = random.nextInt(2, 14)
                                val kept = have(at(day), card = random.nextInt(1, 3))
                                val removed = have(at(day), card = random.nextInt(1, 3))
                                phone.does(kept, removed)
                                phone.does(
                                    gone(removed.copyId, at(day + 1)),
                                    altered(kept.copyId, at(day + 1), version = "reverse"),
                                )
                            }
                        }
                    }
                val delivering =
                    pool.submit {
                        for (day in (2..15) + (2..15).reversed()) {
                            sync.prices(
                                june(day),
                                price("en/moss-1", 100L + day),
                                price("en/moss-1", 300, version = "reverse"),
                                price("en/moss-2", 10L * day),
                            )
                            sync.prices(june(day), price("en/moss-2", 10L * day + 1))
                        }
                    }
                (writing + delivering).forEach { it.get() }
            } finally {
                pool.shutdownNow()
            }
            val anna = phone(device = "check")
            val news = news(anna)
            assertThat(news.june[15]!!.copies).isEqualTo(writers * rounds)

            server.recalculate()

            val after = news(anna, news.cursor)
            assertThat(after.days).isEmpty()
            assertThat(news(anna).byName).isEqualTo(news.byName)
        }
    }

    /** What happened to a copy. [before] has the version it had until a time. */
    private class Copy(
        val id: String,
        val card: Int,
        val addedAt: Long,
        var state: State,
    ) {
        var removedAt: Long? = null
        val before = ArrayList<Pair<Long, State>>()
    }

    private data class State(
        val version: String,
        val condition: String,
        val grading: Map<String, Any>?,
    )

    /** What the price depends on: the card and version, and the share. */
    private data class Held(
        val series: Pair<Int, String>,
        val share: Int,
    )

    private data class Price(
        val amount: Long,
        val isLow: Boolean,
    )

    /** By card and version: the amount of each delivered day, null when a line said there is none. */
    private class Model {
        val copies = ArrayList<Copy>()
        val prices = HashMap<Pair<Int, String>, TreeMap<LocalDate, Price?>>()
        var newest: LocalDate? = null
    }
}
