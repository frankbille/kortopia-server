package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** What the numbers of a day are. Today is 2030-06-15. */
class ValuesTest {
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

    private fun deliver(day: Int, vararg lines: Any) = sync.prices(june(day), *lines)

    private fun one(amount: Long?, low: Long? = null) = price("en/moss-1", amount, low = low)

    private fun two(amount: Long?) = price("en/moss-2", amount)

    @Test
    fun `a day has a value, and the change since the day before is split into prices and cards`() {
        deliver(11, one(100), two(30))
        deliver(12, one(150), two(30))
        deliver(13, one(150), two(30))
        deliver(14, one(170), two(40))
        phone.does(have(at(11)), have(at(11), card = 1), have(at(13), card = 2), have(at(14), card = 2), have(at(11), card = 3))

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
        assertThat(corrected.june).containsExactlyInAnyOrderEntriesOf(mapOf(14 to Day(120, fromPrices = 20), 15 to Day(100, fromPrices = -20)))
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
                10 to first(100), 11 to Day(100, older = 1), 12 to Day(100, older = 1), 13 to Day(100, older = 1),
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

        assertThat(days()).containsExactlyInAnyOrderEntriesOf(mapOf(12 to first(100), 13 to Day(100), 14 to Day(100)))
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

        assertThat(days()).containsExactlyInAnyOrderEntriesOf(mapOf(12 to first(200, 2), 13 to Day(200, 2), 14 to Day(200, 2)))
    }

    @Test
    fun `a day begins and ends at midnight in Central Europe, in summer`() {
        sync.daily(13, 14, 15)

        phone.does(have(time("2030-06-14T21:59:59Z")), have(time("2030-06-14T22:00:00Z")))

        assertThat(days()).containsExactlyInAnyOrderEntriesOf(mapOf(14 to first(100), 15 to Day(200, 2, fromCards = 100)))
    }

    @Test
    fun `a day begins and ends at midnight in Central Europe, in winter`() {
        for (day in listOf("2030-01-09", "2030-01-10", "2030-01-11")) sync.prices(day, one(100))

        phone.does(have(time("2030-01-10T22:59:59Z")), have(time("2030-01-10T23:00:00Z")))

        assertThat(news().byName).containsExactlyInAnyOrderEntriesOf(
            mapOf("cardmarket EUR 2030-01-10" to first(100), "cardmarket EUR 2030-01-11" to Day(200, 2, fromCards = 100)),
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

        val answer = phone.client.post("/portfolio/import", mapOf("entries" to listOf(entry(quantity = 3) + ("addedAt" to at(11)))))
        assertThat(answer["added"].asInt()).isEqualTo(3)

        assertThat(days()).containsExactlyInAnyOrderEntriesOf(mapOf(11 to first(300, 3), 12 to Day(300, 3), 13 to Day(300, 3)))
    }
}
