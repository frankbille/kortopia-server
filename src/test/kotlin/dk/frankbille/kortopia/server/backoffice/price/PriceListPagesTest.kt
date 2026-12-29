package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.cardIds
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.removed
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers

/** The largest changes, what looks like a fault, a card's prices, and who gets to see it. */
class PriceListPagesTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun page(address: String) = browser.prices(server, address)

    @Nested
    inner class LargestChanges {

        @Test
        fun `the largest changes are by amount or percent, since a day, a week or a month, of usual prices only`() {
            val (a, b, c, d, e) = sync.library(7)
            val offered = ids(7)[5]
            val gone = ids(7)[6]
            val japanese = sync.library(1, "ja/koke1").single()
            sync.day("2030-05-15", a to 4000L)
            // Nothing came on the 7th, a week before the 14th.
            sync.day(june(6), a to 500L)
            sync.prices(
                june(13),
                price(a, 1000),
                price(b, 100),
                price(c, 10),
                price(d, 5000),
                price(e, 300),
                price(offered, null, low = 100),
                price(gone, 100),
                price(japanese, 100),
            )
            sync.prices(
                june(14),
                price(a, 2000),
                price(b, 400),
                price(c, 50),
                price(d, 4000),
                price(e, 100),
                price(offered, null, low = 900),
                price(gone, 9000),
                price(japanese, 800),
            )
            sync.day(june(13), a to 100L, source = "tcgplayer", currency = "USD")
            sync.day(june(14), a to 300L, source = "tcgplayer", currency = "USD")
            sync.cards(removed(gone))

            val page = page("/changes")
            assertThat(page.text).contains("From 13 June 2030 to 14 June 2030.")
            // The rises and then the falls. From 1 EUR, so `c` at 0.50 isn't there.
            assertThat(page.cardIds).containsExactly(a, japanese, b, d, e)
            assertThat(page.rows).contains(
                listOf("Pebblit 001 · normal Moss Hollow · English", "10.00 EUR", "20.00 EUR", "+10.00 EUR +100%"),
                listOf("Pebblit 005 · normal Moss Hollow · English", "3.00 EUR", "1.00 EUR", "−2.00 EUR −66.7%"),
            )
            assertThat(page("/changes?by=percent").cardIds).containsExactly(japanese, b, a, e, d)
            assertThat(page("/changes?by=percent&least=0").cardIds).containsExactly(japanese, c, b, a, e, d)
            assertThat(page("/changes?least=0").cardIds).containsExactly(a, japanese, b, c, d, e)
            assertThat(page("/changes?least=5").cardIds).containsExactly(a, japanese, d)
            assertThat(page("/changes?least=20").cardIds).containsExactly(a, d)
            assertThat(page("/changes?language=en").cardIds).containsExactly(a, b, d, e)
            assertThat(page("/changes?language=ja").cardIds).containsExactly(japanese)

            val week = page("/changes?since=week")
            assertThat(week.text).contains("From 6 June 2030 to 14 June 2030.", "Falls None.")
            assertThat(
                week.rows,
            ).contains(
                listOf("Pebblit 001 · normal Moss Hollow · English", "5.00 EUR", "20.00 EUR", "+15.00 EUR +300%"),
            )
            val month = page("/changes?since=month")
            assertThat(month.text).contains("From 15 May 2030 to 14 June 2030.", "Rises None.")
            assertThat(
                month.rows,
            ).contains(
                listOf("Pebblit 001 · normal Moss Hollow · English", "40.00 EUR", "20.00 EUR", "−20.00 EUR −50.0%"),
            )

            val dollars = page("/changes?from=tcgplayer-USD")
            assertThat(
                dollars.rows,
            ).contains(listOf("Pebblit 001 · normal Moss Hollow · English", "1.00 USD", "3.00 USD", "+2.00 USD +200%"))
            assertThat(dollars.text).contains("From 1 USD").doesNotContain("EUR 1.00", "10.00 EUR")
            assertThat(dollars.cardIds).containsExactly(a)
        }
    }

    @Nested
    inner class LooksLikeAFault {

        @Test
        fun `a fault is at least ten times and 5 of the currency, also a jump that comes back and a lone offer`() {
            val all = sync.library(8)
            val (stays, almost, cheap, small, fall) = all
            val offer = all[5]
            val back = all[6]
            val gone = all[7]
            val japanese = sync.library(1, "ja/koke1").single()
            sync.day("2030-04-01", japanese to 600L)
            sync.day("2030-04-02", japanese to 6000L)
            sync.day(june(12), back to 1000L)
            sync.prices(
                june(13),
                price(stays, 600),
                price(almost, 600),
                price(cheap, 49),
                price(small, 50),
                price(fall, 6000),
                price(offer, 6000),
                price(back, 20_000),
                price(gone, 600),
            )
            sync.prices(
                june(14),
                price(stays, 6000),
                price(almost, 5999),
                price(cheap, 490),
                price(small, 500),
                price(fall, 600),
                price(offer, null, low = 100),
                price(back, 1000),
                price(gone, 6000),
            )
            sync.cards(removed(gone))

            val page = page("/faults")
            assertThat(page.text).contains("at least 10 times", "at least 5.", "All languages English Japanese")
            // The newest first, then the highest price.
            assertThat(page.cardIds).containsExactly(back, stays, fall, offer, small)

            fun row(
                number: String,
                day: String,
            ) = page.rows
                .single {
                    it.size == 4 &&
                        it[0].startsWith("Pebblit $number ") &&
                        it[2].contains(day)
                }.drop(1)
            assertThat(
                row("001", june(14)),
            ).containsExactly("6.00 EUR 2030-06-13", "↑ 60.00 EUR 2030-06-14", "60.00 EUR")
            assertThat(
                row("005", june(14)),
            ).containsExactly("60.00 EUR 2030-06-13", "↓ 6.00 EUR 2030-06-14", "6.00 EUR")
            assertThat(
                row("006", june(14)),
            ).containsExactly("60.00 EUR 2030-06-13", "↓ 1.00 EUR Only an offer 2030-06-14", "1.00 EUR")
            assertThat(
                row("007", june(13)),
            ).containsExactly("10.00 EUR 2030-06-12", "↑ 200.00 EUR 2030-06-13", "10.00 EUR Came back on 2030-06-14")
            assertThat(
                row("007", june(14)),
            ).containsExactly("200.00 EUR 2030-06-13", "↓ 10.00 EUR 2030-06-14", "10.00 EUR This is it coming back")
            assertThat(page.rows.filter { it.size == 4 }).hasSize(1 + 6)

            assertThat(page("/faults?period=all").cardIds).containsExactly(back, stays, fall, offer, small, japanese)
            assertThat(page("/faults?period=all&language=ja").cardIds).containsExactly(japanese)
            assertThat(page("/faults?language=ja").text).contains("None.")
            assertThat(page("/faults?period=all&language=en").cardIds).doesNotContain(japanese).hasSize(5)
            server.settled()
            assertThat(browser.get("/backoffice/prices").text).contains("5 changes that day look like faults")
        }

        @Test
        fun `more than 50 that look like faults are on more pages, which keep what was asked for`() {
            val cards = sync.library(51)
            sync.day(june(13), cards, 100)
            sync.day(june(14), cards, 1000)
            val first = page("/faults?period=all")
            assertThat(first.cardIds).hasSize(50)
            val next = first.links.single { "page=2" in it }
            assertThat(next).contains("period=all")
            assertThat(browser.get(next).cardIds).hasSize(1).doesNotContainAnyElementsOf(first.cardIds)
        }
    }

    @Nested
    inner class PricesOfACard {

        @Test
        fun `a card has a chart and the numbers for each version and currency, with gaps where days are missing`() {
            val (card, priceless) = sync.library(2)

            fun day(
                day: Int,
                usual: Long,
                low: Long,
            ) = sync.prices(june(day), price(card, usual, low = low), price(card, null, "reverse", low = 5))
            day(10, 100, 50)
            day(11, 200, 60)
            day(13, 300, 70)
            day(14, 150, 80)
            sync.day(june(14), card to 900L, source = "tcgplayer", currency = "USD")

            fun shown(address: String) =
                browser.get(PageAddresses.card(card) + address).also {
                    assertThat(it.status).describedAs(address).isEqualTo(200)
                }
            server.settled()

            val page = shown("")
            assertThat(
                page.text,
            ).contains(
                "Prices over time",
                "normal cardmarket, EUR Usual price Lowest offer",
                "reverse cardmarket, EUR Lowest offer",
                "normal tcgplayer, USD Usual price",
            )
            assertThat(page.text).contains(
                "The usual price was highest on 13 June 2030, 3.00 EUR, and lowest on 10 June 2030, 1.00 EUR. No price on 1 day: 12 June 2030.",
                "The lowest offer was 0.05 EUR all the time.",
                "The usual price was 9.00 USD all the time.",
            )
            val usual = page.paths("main")
            val offers = page.paths("other")
            assertThat(usual).hasSize(2)
            assertThat(offers).hasSize(2)
            for (line in listOf(usual[0], offers[0], offers[1])) {
                assertThat(line.times('M')).describedAs(line).isEqualTo(2)
                assertThat(line.times('L')).describedAs(line).isEqualTo(2)
            }
            assertThat(usual[1]).describedAs("one day of dollars").matches("M[0-9.]+ [0-9.]+h0")
            assertThat(
                page.rows,
            ).containsSubsequence(
                listOf("2030-06-14", "1.50 EUR", "0.80 EUR"),
                listOf("2030-06-13", "3.00 EUR", "0.70 EUR"),
                listOf("2030-06-11", "2.00 EUR", "0.60 EUR"),
            )
            assertThat(page.rows).contains(listOf("2030-06-14", "–", "0.05 EUR"), listOf("2030-06-14", "9.00 USD", "–"))

            sync.day("2030-01-05", card to 1000L)
            server.settled()
            for (all in listOf(
                "",
                "?period=all",
            )) {
                assertThat(shown(all).rows.map { it[0] }).describedAs(all).contains("2030-01-05")
            }
            val quarter = shown("?period=3-months")
            assertThat(quarter.rows.map { it[0] }).contains("2030-06-10").doesNotContain("2030-01-05")

            assertThat(browser.get(PageAddresses.card(priceless)).text).doesNotContain("Prices over time")
            sync.cards(removed(card))
            server.settled()
            assertThat(shown("").text).contains("This card was removed", "Prices over time")
            assertThat(shown("").paths("main")).hasSize(2)
        }

        @Test
        fun `a card that has had no price all the time shown isn't said to miss it on only one day`() {
            val card = sync.library(1).single()
            sync.day("2030-01-05", card to 100L)
            for (day in 12..14) sync.day(june(day), card to null)
            server.settled()
            val text = browser.get(PageAddresses.card(card) + "?period=3-months").text
            assertThat(text).contains("No price in this time.").doesNotContain("No price on 1 day")
        }
    }

    @Nested
    inner class WhatIsAskedFor {

        @Test
        fun `what is strange in the address gives the page as it is without it, and is never written back as it is`() {
            val cards = sync.library(2)
            sync.day(june(13), cards, 100)
            sync.day(june(14), cards, 2000)

            fun encoded(text: String) = URLEncoder.encode(text, Charsets.UTF_8)
            val nasty = encoded("\"><zz a='1'>")

            fun main(page: Page) = page.text

            for ((path, queries) in listOf(
                "" to listOf("from=nonsense", "language=xx", "period=abc", "from=$nasty&language=$nasty&period=$nasty"),
                "/days" to
                    listOf(
                        "from=nonsense",
                        "language=xx",
                        "year=abc",
                        "page=-5",
                        "page=99999999999999999999",
                        "year=$nasty&page=$nasty&$nasty=$nasty",
                    ),
                "/changes" to
                    listOf(
                        "from=nonsense",
                        "language=xx",
                        "since=abc",
                        "by=abc",
                        "least=-1",
                        "least=99999999999999999999",
                        "since=$nasty&by=$nasty&least=$nasty",
                    ),
                "/faults" to
                    listOf(
                        "language=xx",
                        "period=abc",
                        "page=-5",
                        "page=99999999999999999999",
                        "language=$nasty&period=$nasty&page=$nasty&$nasty=1",
                    ),
            )) {
                val usual = main(page(path))
                for (query in queries) {
                    val asked = page("$path?$query")
                    assertThat(main(asked)).describedAs("$path?$query").isEqualTo(usual)
                    assertThat(asked.html).describedAs("$path?$query").doesNotContain("<zz", "a='1'")
                }
            }
            for (query in listOf("period=abc", "period=$nasty")) {
                val card = browser.get(PageAddresses.card(cards[0]) + "?$query")
                assertThat(card.status).isEqualTo(200)
                assertThat(card.html).doesNotContain("<zz").contains("Prices over time")
            }
        }

        @Test
        fun `nobody gets the pages about prices without signing in to the backoffice`() {
            val cards = sync.library(1)
            sync.day(june(14), cards)
            server.settled()
            val keys = listOf(server.admin().key, server.signedIn("mira").key, sync.key).map { it!! }
            val others =
                listOf(emptyArray<String>()) +
                    keys.flatMap {
                        listOf(
                            arrayOf("Authorization", "Bearer $it"),
                            arrayOf("Cookie", "kortopia-backoffice=$it"),
                        )
                    }
            for (address in listOf("", "/days", "/changes", "/faults").map { PageAddresses.PRICES + it }) {
                for (headers in others) {
                    val request = HttpRequest.newBuilder(URI("http://localhost:${server.port}$address"))
                    if (headers.isNotEmpty()) request.header(headers[0], headers[1])
                    val answer = Server.http.send(request.build(), BodyHandlers.ofString())
                    assertThat(answer.statusCode()).describedAs(address).isEqualTo(303)
                    assertThat(answer.headers().firstValue("Location").get()).startsWith("/backoffice/sign-in")
                    assertThat(answer.body()).describedAs(address).isEmpty()
                    assertThat(answer.headers().firstValue("Cache-Control").get()).isEqualTo("no-store")
                }
            }
        }
    }
}
