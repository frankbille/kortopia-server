package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.backoffice.cardIds
import dk.frankbille.kortopia.server.backoffice.row
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** The overview of prices, and day by day. */
class PricePagesTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun page(address: String = "") = browser.prices(server, address)

    /** The rows of the table of periods that begin with [since]. */
    private fun Page.period(since: String) = rows.single { it.size == 4 && it[0].startsWith(since) }

    @Nested
    inner class TheOverview {

        @Test
        fun `an empty server says on all four pages that there is nothing`() {
            for ((address, words) in listOf(
                "" to "There are no prices yet",
                "/days" to "There are no prices yet",
                "/changes" to "There are no prices yet",
                "/faults" to "None.",
            )) {
                val page = page(address)
                assertThat(page.text).describedAs(address).contains(words)
                assertThat(page.html).describedAs(address).doesNotContain("viewBox=\"0 0 1000 250\"", "class=\"month\"")
            }
            assertThat(page().text).contains("Nothing to add up yet", "There are no cards yet")
        }

        @Test
        fun `with only one day there is nothing to compare with, and the charts show that day`() {
            val cards = sync.library(2)
            sync.day(june(14), cards)

            val page = page()
            assertThat(
                page.text,
            ).contains(
                "There is only one day, so nothing to compare with yet",
                "One of each version 2.00 EUR 14 June 2030 Prices in it 2",
            ).doesNotContain("divided into the two")
            assertThat(
                page.rows,
            ).contains(listOf("English cardmarket, EUR 14 June 2030", "2", "No day before to compare with"))
            assertThat(page.paths("main").single()).matches("M100 [0-9.]+H900")
            assertThat(page.paths("bars").single().times('M')).isEqualTo(1)
            assertThat(
                page("/changes").text,
            ).contains(
                "There are no prices from so long before, so nothing to compare with yet",
            ).doesNotContain("Rises")
            assertThat(page("/days").rows).contains(listOf("2030-06-14", "2", "–", "–", "2.00 EUR", "–", "–"))
            assertThat(page("/faults").text).contains("None.")
        }

        @Test
        fun `the newest day is by source and language, and euro and dollars are never added up`() {
            val english = sync.library(2)
            val japanese = sync.library(2, "ja/koke1")
            sync.day(june(13), english[0] to 100L, english[1] to 200L)
            sync.day(june(14), english[0] to 110L, english[1] to 200L, japanese[0] to 500L, japanese[1] to 700L)
            sync.day(june(14), english[0] to 900L, source = "tcgplayer", currency = "USD")

            val page = page()
            assertThat(page.rows).containsSubsequence(
                listOf("English cardmarket, EUR 14 June 2030", "2", "1", "0", "1"),
                listOf("Japanese cardmarket, EUR 14 June 2030", "2", "0", "0", "0"),
                listOf("English tcgplayer, USD 14 June 2030", "1", "No day before to compare with"),
            )
            assertThat(page.text).contains("cardmarket, EUR tcgplayer, USD All languages English Japanese")
            // 3.10 EUR and 12.00 EUR of a new language. Dollars are in neither, and 24.10 is nowhere.
            assertThat(
                page.text,
            ).contains("One of each version 15.10 EUR 14 June 2030 Prices in it 4").doesNotContain("24.10")
            // What a new language brings "came or went", only the one card that costs more "rose or fell".
            for (since in listOf("The day before", "All days")) {
                assertThat(
                    page.period(since),
                ).containsExactly("$since 13 June 2030", "+3.3% +0.10 EUR", "+12.00 EUR", "+12.10 EUR")
            }
            assertThat(
                page.rows
                    .filter {
                        it.size == 4
                    }.map { it[0] },
            ).containsExactly("Since", "The day before 13 June 2030", "All days 13 June 2030")

            assertThat(page("?language=ja").text).contains("One of each version 12.00 EUR 14 June 2030 Prices in it 2")
            assertThat(
                page("?language=en").period("All days"),
            ).containsExactly("All days 13 June 2030", "+3.3% +0.10 EUR", "0.00 EUR", "+0.10 EUR")
            val dollars = page("?from=tcgplayer-USD")
            assertThat(dollars.text).contains("One of each version 9.00 USD").doesNotContain("15.10 EUR")
            assertThat(
                dollars.links,
            ).contains(
                "/backoffice/prices?from=cardmarket-EUR",
                "/backoffice/prices?from=tcgplayer-USD&period=3-months",
            )
            assertThat(
                page("/days?from=tcgplayer-USD").rows,
            ).contains(listOf("2030-06-14", "1", "–", "–", "9.00 USD", "–", "–"))
        }

        @Test
        fun `the same day delivered again with other amounts changes the pages`() {
            val cards = sync.library(2)
            sync.day(june(13), cards, 1000)
            sync.day(june(14), cards, 1000)
            assertThat(page().text).contains("One of each version 20.00 EUR")
            assertThat(page("/faults").text).contains("None.")

            sync.day(june(14), cards[0] to 20_000L, cards[1] to 1200L)
            val overview = page()
            assertThat(overview.text).contains("One of each version 212.00 EUR", "1 change that day looks like a fault")
            assertThat(overview.rows).contains(listOf("English cardmarket, EUR 14 June 2030", "2", "2", "0", "0"))
            assertThat(
                page("/days").rows,
            ).contains(listOf("2030-06-14", "2", "2", "0", "212.00 EUR", "+192.00 EUR", "0.00 EUR"))
            assertThat(page("/changes").rows.map { it.getOrNull(2) }).contains("200.00 EUR", "12.00 EUR")
            assertThat(page("/faults").cardIds).containsExactly(cards[0])
        }

        @Test
        fun `the faults named on the overview are those of the newest day of each source`() {
            val cards = sync.library(2)
            sync.day(june(10), cards[0] to 100L, source = "tcgplayer", currency = "USD")
            sync.day(june(11), cards, 1000)
            sync.day(june(12), cards, 20_000)
            sync.day(june(14), cards, 20_000)
            assertThat(
                page().text,
            ).describedAs("nothing jumped on the 14th, or on the 10th in dollars").doesNotContain("that day look")
        }
    }

    @Nested
    inner class CardsWithoutAPrice {

        /** One card costs a price, one has lost it, and one never had one. */
        private fun priceless() {
            val cards = sync.library(3)
            sync.day(june(12), cards[0] to 100L, cards[1] to 100L)
            sync.day(june(14), cards[0] to 100L, cards[1] to null)
        }

        @Test
        fun `cards without a price are counted as on the pages about what is missing`() {
            priceless()
            val page = page()
            assertThat(page.rows).contains(listOf("English", "2 of 3", "1", "1", "2"))

            fun listed(query: String) =
                browser
                    .get("/backoffice/missing/prices/csv$query")
                    .html
                    .trimEnd()
                    .split("\r\n")
                    .size - 1
            // Never had one, and had one and lost it, are all without a price.
            assertThat(listed("?show=all&language=en")).isEqualTo(1 + 1)
            assertThat(listed("?language=en")).isEqualTo(2)
            assertThat(
                page.links,
            ).contains("/backoffice/missing/prices?show=all&language=en", "/backoffice/missing/prices?language=en")
        }

        @Test
        fun `a number of cards without a price links to a list of that many`() {
            priceless()
            val link = Regex("<a href=\"(/backoffice/missing/prices\\?show=all[^\"]*)\">2</a>").find(page().html)!!
            assertThat(browser.get(link.groupValues[1].replace("&amp;", "&")).cardIds).hasSize(2)
        }
    }

    @Nested
    inner class DaysThatStandOut {

        @Test
        fun `missing days are none, one line for several in a row, and a break in the line of the chart`() {
            val cards = sync.library(2)
            for (day in listOf(8, 9, 12, 13)) sync.day(june(day), cards)

            val days = page("/days")
            // Also the 14th, which is after the newest. Today isn't missing yet.
            assertThat(
                days.text,
            ).contains("Days that stand out 14 June 2030: no prices 10–11 June 2030: no prices How many")
            assertThat(Regex("<td class=\"none\">").findAll(days.html).count()).isEqualTo(3)
            assertThat(
                days.rows
                    .filter {
                        "No prices" in it
                    }.map { it[0] },
            ).containsExactly("2030-06-14", "2030-06-11", "2030-06-10")
            assertThat(days.rows.flatten()).contains("8 2", "10 none", "14 none", "15").doesNotContain("15 none")

            val overview = page()
            val line = overview.paths("main").single()
            assertThat(line.times('M')).describedAs(line).isEqualTo(2)
            assertThat(line.times('L')).describedAs(line).isEqualTo(2)
            assertThat(overview.paths("bars").single().times('M')).isEqualTo(4)
            assertThat(overview.paths("gap").map { it.times('M') }).containsExactly(3, 3)
            assertThat(overview.rows).contains(listOf("2030-06-11", "No prices", "0"))
            // Since the day before is since the last one with prices.
            assertThat(overview.period("The day before")[0]).isEqualTo("The day before 12 June 2030")
        }

        @Test
        fun `a day that came only in part is said to be so, and isn't in the value of all cards`() {
            val cards = sync.library(10)
            sync.day(june(11), cards)
            sync.day(june(12), cards)
            sync.day(june(13), cards.take(5))
            sync.day(june(14), cards)

            val days = page("/days")
            assertThat(days.text).contains("13 June 2030: only a part, English 5 of about 10", "13 part 5")
            assertThat(Regex("<td class=\"part\">").findAll(days.html).count()).isEqualTo(1)
            assertThat(
                days.rows,
            ).contains(listOf("2030-06-13", "5 Only a part", "0", "0", "5.00 EUR", "0.00 EUR", "−5.00 EUR"))

            val overview = page()
            val line = overview.paths("main").single()
            assertThat(line.times('M')).describedAs(line).isEqualTo(2)
            assertThat(overview.paths("bars").single().times('M')).describedAs("the part is a bar").isEqualTo(4)
            assertThat(overview.rows).contains(listOf("2030-06-13", "5.00 EUR, only a part", "5"))
            assertThat(
                page("/changes").text,
            ).contains("From 12 June 2030 to 14 June 2030.").doesNotContain("Only a part of the prices came")
            assertThat(browser.get("/backoffice").text).doesNotContain("Only a part")
        }

        /** Two whole days, and then half of the cards. */
        private fun newestInPart() {
            val cards = sync.library(10)
            sync.day(june(12), cards)
            sync.day(june(13), cards)
            sync.day(june(14), cards.take(5))
        }

        @Test
        fun `when the newest day is only a part, the last whole day is used and the first page says so`() {
            newestInPart()
            val overview = page()
            assertThat(
                overview.rows,
            ).contains(listOf("English cardmarket, EUR 14 June 2030", "5 of about 10", "0", "0", "5"))
            assertThat(
                overview.text,
            ).contains(
                "One of each version 10.00 EUR 13 June 2030, the newest day that isn't only a part Prices in it 10",
            )
            assertThat(
                overview.period("The day before"),
            ).containsExactly("The day before 12 June 2030", "0.0% 0.00 EUR", "0.00 EUR", "0.00 EUR")
            val changes = page("/changes")
            assertThat(
                changes.text,
            ).contains(
                "From 13 June 2030 to 14 June 2030.",
                "Only a part of the prices came on 14 June 2030, so cards may be missing here.",
            )
            assertThat(
                browser.get("/backoffice").text,
            ).contains(
                "Something looks wrong Only a part of the prices came from cardmarket (EUR) on 14 June 2030: English 5 of about 10",
            )
        }

        @Test
        fun `the number of prices on a newest day that is only a part is a bar too`() {
            newestInPart()
            assertThat(
                page().paths("bars").single().times('M'),
            ).describedAs("bars for the 12th, 13th and 14th").isEqualTo(3)
        }

        @Test
        fun `a language that is missing altogether makes the day a part, and there was a day before it`() {
            val english = sync.library(10)
            val japanese = sync.library(2, "ja/koke1")
            sync.day(june(13), english + japanese)
            sync.day(june(14), english)

            assertThat(browser.get("/backoffice").also { server.settled() }.status).isEqualTo(200)
            val overview = page()
            assertThat(
                browser.get("/backoffice").text,
            ).contains("Only a part of the prices came from cardmarket (EUR) on 14 June 2030: Japanese none of about 2")
            val row = overview.row("Japanese cardmarket")
            assertThat(row.take(2)).containsExactly("Japanese cardmarket, EUR 14 June 2030", "0 of about 2")
            // The 13th is a day before, with both languages.
            assertThat(row).doesNotContain("No day before to compare with")
        }

        @Test
        fun `four fifths is no part, less is, and more than usual isn't strange`() {
            val cards = sync.library(15)
            sync.day(june(11), cards.take(10))
            sync.day(june(12), cards.take(8))
            sync.day(june(13), cards)
            sync.day(june(14), cards.take(7))
            val days = page("/days")
            assertThat(
                days.text,
            ).contains("Days that stand out 14 June 2030: only a part, English 7 of about 10 How many")
        }

        @Test
        fun `a change that lasts becomes what is usual`() {
            val cards = sync.library(10)
            // Fourteen days with ten, and then nine with five.
            for (day in 23..31) sync.day("2030-05-$day", cards)
            for (day in 1..5) sync.day(june(day), cards)
            for (day in 6..14) sync.day(june(day), cards.take(5))
            val rows = page("/days").rows.filter { it.size == 7 }.associate { it[0] to it[1] }
            assertThat((6..13).map { rows[june(it)] }).containsOnly("5 Only a part")
            assertThat(rows[june(14)]).isEqualTo("5")
            assertThat(browser.get("/backoffice").text).doesNotContain("Only a part")
        }

        @Test
        fun `what rose between two whole days isn't called prices that came or went, though a part lies between`() {
            val cards = sync.library(10)
            sync.day(june(12), cards)
            sync.day(june(13), cards.take(5))
            sync.day(june(14), *cards.map { it to if (it == cards[9]) 200L else 100L }.toTypedArray())
            // All ten had a price on the 12th and on the 14th, and one of them rose.
            assertThat(
                page().period("The day before"),
            ).containsExactly("The day before 12 June 2030", "+10.0% +1.00 EUR", "0.00 EUR", "+1.00 EUR")
        }
    }

    @Nested
    inner class DayByDay {

        @Test
        fun `day by day is shown a year at a time, 31 days on a page`() {
            val cards = sync.library(1)
            sync.day("2029-12-31", cards)
            sync.day(june(14), cards)

            val days = page("/days")
            assertThat(
                days.text,
            ).contains("2030 2029", "How many prices came in 2030", "1 January 2030 – 13 June 2030: no prices")
            assertThat(days.rows.count { it.size in 2..7 && it[0].startsWith("2030-") }).isEqualTo(31)
            val next = days.links.single { "page=2" in it }
            assertThat(
                browser.get(next).rows.map { it.firstOrNull() },
            ).contains("2030-05-14").doesNotContain("2030-06-14")
            val before = page("/days?year=2029")
            assertThat(before.text).contains("How many prices came in 2029", "December 2029")
            assertThat(before.rows).contains(listOf("2029-12-31", "1", "–", "–", "1.00 EUR", "–", "–"))
        }
    }
}
