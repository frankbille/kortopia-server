package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.backoffice.cardIds
import dk.frankbille.kortopia.server.backoffice.pictures
import dk.frankbille.kortopia.server.backoffice.row
import dk.frankbille.kortopia.server.backoffice.setIds
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.fingerprintLine
import dk.frankbille.kortopia.server.fixture.fingerprints
import dk.frankbille.kortopia.server.fixture.images
import dk.frankbille.kortopia.server.fixture.picture
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.removedFingerprints
import dk.frankbille.kortopia.server.fixture.saved
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.web.util.HtmlUtils
import java.net.URLEncoder

class CardPageControllerTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun browser() = Backoffice.signedIn()

    private fun Browser.page(address: String) =
        get("/backoffice$address").also { assertThat(it.status).describedAs(address).isEqualTo(200) }

    /** Three sets in two series and another language, with something missing of everything. */
    private fun library() {
        sync.sets(
            set(
                "en/moss1",
                "name" to "Moss Hollow",
                "series" to "Old Moss",
                "code" to "MOS",
                "releaseDate" to "2020-02-01",
                "official" to 4,
            ),
            set(
                "en/moss2",
                "name" to "Moss Return",
                "series" to "Old Moss",
                "releaseDate" to "2021-02-01",
                "official" to 2,
            ),
            set("en/fern1", "name" to "Fern Valley", "releaseDate" to "2022-02-01"),
            set(
                "ja/koke1",
                "name" to "苔の谷",
                "names" to mapOf("en" to "Moss Valley"),
                "releaseDate" to "2019-02-01",
                "official" to 3,
            ),
        )
        sync.cards(
            card(
                "en/moss1-001",
                more =
                    arrayOf("name" to "Pebblit", "versions" to listOf("normal", "reverse"), "position" to 1),
            ),
            card("en/moss1-002", more = arrayOf("name" to "Pébblit", "position" to 2)),
            card("en/moss1-004", more = arrayOf("name" to "Pebblit ex", "printed" to "004/004", "position" to 4)),
            card("en/moss1-005", more = arrayOf("name" to "Gravelit", "position" to 5)),
            card("en/moss2-1"),
            card("en/moss2-2"),
            card("ja/koke1-001", more = arrayOf("name" to "ガラリ", "names" to mapOf("en" to "Garari"))),
        )
        sync.images(
            "large:en/moss1-001" to picture(300, 420),
            "large:en/moss1-002" to picture(300, 420),
            "large:en/moss2-1" to picture(300, 420),
        )
        sync.prices(
            "2030-06-14",
            price("en/moss1-001", 123_456, low = 20),
            price("en/moss1-001", null, "reverse", low = 5),
            price("en/moss1-002", 300),
        )
    }

    /** A set of cards that are only numbers. */
    private fun numbered(
        id: String,
        official: Int?,
        vararg numbers: String,
        more: Array<Pair<String, Any?>> = emptyArray(),
    ) {
        sync.sets(set(id, "official" to official, *more))
        if (numbers.isNotEmpty()) {
            sync.cards(*numbers.mapIndexed { at, number -> card("$id-$at", id, "number" to number) }.toTypedArray())
        }
    }

    @Nested
    inner class TheLists {

        @Test
        fun `an empty server says that there is nothing`() {
            val browser = browser()
            val nothing = "(?i)\\b(no|nothing|none)\\b"
            for (path in listOf(
                "/cards",
                "/cards?q=pebblit",
                "/missing",
            )) {
                assertThat(browser.page(path).text).describedAs(path).containsPattern(nothing)
            }
            for (kind in listOf("pictures", "prices", "sets", "removed")) {
                for (query in listOf("", "?show=sets", "?show=all")) {
                    assertThat(browser.page("/missing/$kind$query").text)
                        .describedAs(kind + query)
                        .containsPattern(nothing)
                    val lines =
                        browser
                            .page("/missing/$kind/csv$query")
                            .html
                            .trimEnd()
                            .split("\r\n")
                    assertThat(lines)
                        .describedAs(kind + query)
                        .hasSize(1)
                }
            }
            assertThat(browser.get("/backoffice/cards/en").status).isEqualTo(404)
        }

        @Test
        fun `cards with a fingerprint of the newest method are counted, in each language, series, set and in total`() {
            library()
            sync.cards(card("en/moss2-3"))
            sync.fingerprints(
                fingerprintLine("en/moss1-001", 1),
                fingerprintLine("en/moss1-002", 1),
                fingerprintLine("en/moss1-004", 1),
                fingerprintLine("en/moss2-1", 1),
                fingerprintLine("en/moss2-3", 1),
                fingerprintLine("ja/koke1-001", 1),
            )
            sync.fingerprints(removedFingerprints("en/moss1-004"))
            sync.cards(removed("en/moss2-3"))
            server.jdbcTemplate.update(
                "INSERT INTO card_fingerprint (method, card_id, language, amount, pictures, content, rev) " +
                    "VALUES ('another', 'en/moss1-005', 'en', 1, '[]', decode('00', 'hex'), 1)",
            )
            val browser = browser()

            val all = browser.page("/cards")
            assertThat(all.text).contains("With a fingerprint 4 57%")
            assertThat(all.text).contains("A fingerprint is what the scanner in the app recognises a card by.")
            assertThat(all.rows.first().last()).isEqualTo("With a fingerprint")
            assertThat(all.row("English")[6]).contains("50%", "3")
            assertThat(all.row("Japanese")[6]).contains("100%", "1")
            val english = browser.page("/cards/en")
            assertThat(english.text).contains("With a fingerprint 3 50%")
            assertThat(english.row("Old Moss")[6]).contains("50%", "3")
            assertThat(english.row("Moss Hollow")[6]).contains("50%", "2")
            assertThat(english.row("Moss Return")[6]).contains("50%", "1")
            assertThat(english.row("Fern Valley")[6]).isEqualTo("–")
            assertThat(browser.page("/cards/en/set/moss1").text).contains("With a fingerprint 2 50%")
        }

        @Test
        fun `the languages are counted, without what is removed`() {
            library()
            sync.sets(set("en/gone"))
            sync.sets(removed("en/gone"))
            sync.cards(card("en/moss2-3"))
            sync.images("large:en/moss2-3" to picture(300, 420))
            sync.prices("2030-06-14", price("en/moss2-3", 100))
            sync.cards(removed("en/moss2-3"))
            val page = browser().page("/cards")

            val english = page.row("English")
            assertThat(english[2]).startsWith("6").contains("3 sets")
            assertThat(english[3]).contains("83%", "5 of 6")
            assertThat(english[4]).contains("50%", "3")
            assertThat(english[5]).contains("33%", "2")
            val japanese = page.row("Japanese")
            assertThat(japanese[2]).startsWith("1").contains("1 set")
            assertThat(japanese[3]).contains("33%", "1 of 3")
            assertThat(japanese[4]).contains("0%")
            assertThat(japanese[5]).contains("0%")
            assertThat(page.rows.indexOf(english)).isLessThan(page.rows.indexOf(japanese))
        }

        @Test
        fun `from a language to a series, a set and a card, and back`() {
            library()
            val browser = browser()
            assertThat(browser.page("/cards").links).contains("/backoffice/cards/en", "/backoffice/cards/ja")
            val english = browser.page("/cards/en")
            assertThat(english.links)
                .contains("/backoffice/cards", "/backoffice/cards/en?series=Old+Moss", "/backoffice/cards/en?series=")
            assertThat(english.text).contains("Old Moss", "Without a series")

            val series = browser.page("/cards/en?series=Old+Moss")
            assertThat(series.setIds).containsExactly("en/moss2", "en/moss1")
            assertThat(series.links).contains("/backoffice/cards/en")
            assertThat(browser.page("/cards/en?series=").setIds).containsExactly("en/fern1")
            assertThat(browser.get("/backoffice/cards/en?series=Nothing").status).isEqualTo(404)

            val set = browser.page("/cards/en/set/moss1")
            assertThat(set.links)
                .contains("/backoffice/cards", "/backoffice/cards/en", "/backoffice/cards/en?series=Old+Moss")
            assertThat(set.cardIds).containsExactly("en/moss1-001", "en/moss1-002", "en/moss1-004", "en/moss1-005")
            val card = browser.page("/cards/en/card/moss1-001")
            assertThat(card.links).contains(
                "/backoffice/cards",
                "/backoffice/cards/en",
                "/backoffice/cards/en?series=Old+Moss",
                "/backoffice/cards/en/set/moss1",
            )
        }

        @Test
        fun `a set without cards has none of its printed size, and no share without a size`() {
            numbered("en/empty", 4)
            sync.sets(set("en/nothing", "name" to "Fern Valley"))
            val browser = browser()
            assertThat(browser.page("/cards/en/set/empty").text)
                .containsIgnoringCase("no cards")
                .contains("0 of 4", "0%")
            assertThat(browser.page("/cards/en/set/nothing").text)
                .containsIgnoringCase("no cards")
                .doesNotContain("%", "0 of")
            val list = browser.page("/cards/en")
            assertThat(list.row("Moss Hollow")[3]).contains("0%", "0 of 4")
            assertThat(list.row("Fern Valley")[3]).isEqualTo("–")
        }
    }

    @Nested
    inner class ThePrintedSize {

        /** The cell in the list of sets, and the text of the set's page. */
        private fun printed(
            official: Int?,
            vararg numbers: String,
        ): Pair<String, String> {
            numbered("en/moss1", official, *numbers)
            val browser = browser()
            return browser.page("/cards/en").row("Moss Hollow")[3] to browser.page("/cards/en/set/moss1").text
        }

        @Test
        fun `the numbers up to the printed size are looked for`() {
            val (cell, text) = printed(4, "1", "2", "4", "5")
            assertThat(cell).contains("75%", "3 of 4")
            assertThat(text).contains("3 of 4", "75%").containsPattern("number\\w*\\W+3\\b")
        }

        @Test
        fun `more cards than printed are never more than all`() {
            val (cell, text) = printed(2, "1", "2", "3", "4", "5")
            assertThat(cell).contains("100%", "2 of 2")
            assertThat(text).contains("2 of 2", "100%").doesNotContain("250%", "5 of 2")
        }

        @Test
        fun `two cards with the same number count once`() {
            assertThat(printed(2, "1", "001").first).contains("50%", "1 of 2")
        }

        @Test
        fun `numbers that aren't plain don't count`() {
            assertThat(printed(3, "1", "TG01", "TG02").first).contains("33%", "1 of 3")
        }

        @Test
        fun `a set with only numbers that aren't plain isn't compared`() {
            val (cell, text) = printed(3, "TG01", "TG02")
            assertThat(cell).isEqualTo("–")
            assertThat(text).doesNotContain(" of 3")
        }

        @Test
        fun `a printed size of nothing is one that isn't known`() {
            val (cell, text) = printed(0, "1", "2")
            assertThat(cell).isEqualTo("–")
            assertThat(text).doesNotContain(" of 0")
        }

        @Test
        fun `one missing of 200 is not all`() {
            val (cell, text) = printed(200, *(1..199).map(Int::toString).toTypedArray())
            assertThat(cell).contains("99%", "199 of 200").doesNotContain("100%")
            assertThat(text).containsPattern("number\\w*\\W+200\\b")
        }
    }

    @Nested
    inner class SortingAndPaging {

        /**
         * A has half of its printed size and all pictures, B three quarters and all prices, C no known size and all
         * fingerprints, D no cards and no day.
         */
        private fun shelf() {
            val series = "series" to "Big"
            numbered("en/a", 2, "1", more = arrayOf("name" to "Amber", "releaseDate" to "2020-01-01", series))
            numbered("en/b", 4, "1", "2", "3", more = arrayOf("name" to "Birch", "releaseDate" to "2022-01-01", series))
            numbered("en/c", null, "1", "2", more = arrayOf("name" to "Cedar", "releaseDate" to "2021-01-01", series))
            numbered("en/d", 2, more = arrayOf("name" to "Dune", series))
            sync.images("large:en/a-0" to picture(30, 42), "large:en/b-0" to picture(30, 42))
            sync.prices("2030-06-14", price("en/b-0", 1), price("en/b-1", 1), price("en/b-2", 1), price("en/c-0", 1))
            sync.fingerprints(fingerprintLine("en/b-0", 1), fingerprintLine("en/c-0", 1), fingerprintLine("en/c-1", 1))
        }

        @Test
        fun `sets can be sorted, and what can't be compared is last either way`() {
            shelf()
            val browser = browser()
            for ((sort, order) in listOf(
                "" to "bcad",
                "-released" to "bcad",
                "released" to "acbd",
                "name" to "abcd",
                "-name" to "dcba",
                "-cards" to "bcad",
                "cards" to "dacb",
                "printed" to "dabc",
                "-printed" to "badc",
                "pictures" to "cbad",
                "-pictures" to "abcd",
                "prices" to "acbd",
                "-prices" to "bcad",
                "fingerprints" to "abcd",
                "-fingerprints" to "cbad",
                "nonsense" to "bcad",
                "-" to "bcad",
            )) {
                val page = browser.page("/cards/en?series=Big&sort=$sort")
                assertThat(page.setIds.joinToString("") { it.substringAfter('/') }).describedAs(sort).isEqualTo(order)
            }
        }

        @Test
        fun `the headers keep the series and say the order`() {
            shelf()
            val browser = browser()
            for ((sort, expected) in listOf(
                "" to ("descending" to "released"),
                "name" to ("ascending" to "-name"),
                "nonsense" to ("descending" to "released"),
            )) {
                val page = browser.page("/cards/en?series=Big&sort=$sort")
                assertThat(page.links.filter { "sort=" in it }).hasSize(7).allMatch { "series=Big" in it }
                val here =
                    Regex("<th[^>]*aria-sort=\"(\\w+)\"[^>]*>\\s*<a href=\"([^\"]*)\"").findAll(page.html).single()
                assertThat(here.groupValues[1]).isEqualTo(expected.first)
                assertThat(HtmlUtils.htmlUnescape(here.groupValues[2])).endsWith("sort=${expected.second}")
            }
        }

        @Test
        fun `sets are shown 50 at a time, and the pages keep the series and the order`() {
            sync.sets(
                *(1..51).map { set("en/s$it", "name" to "Set %02d".format(it), "series" to "Big") }.toTypedArray(),
            )
            val browser = browser()
            val first = browser.page("/cards/en?series=Big&sort=name")
            assertThat(first.setIds).hasSize(50).startsWith("en/s1").doesNotContain("en/s51")
            val next = first.links.single { "page=2" in it }
            assertThat(next).contains("series=Big", "sort=name")
            assertThat(browser.get(next).setIds).containsExactly("en/s51")
        }

        @Test
        fun `cards of a set are shown 50 at a time, and the pages keep what is shown`() {
            numbered("en/moss1", 51, *(1..51).map(Int::toString).toTypedArray())
            val browser = browser()
            val first = browser.page("/cards/en/set/moss1?show=no-picture")
            assertThat(first.cardIds).hasSize(50)
            val next = first.links.single { "page=2" in it }
            assertThat(next).contains("show=no-picture")
            assertThat(browser.get(next).cardIds).hasSize(1).doesNotContainAnyElementsOf(first.cardIds)
        }
    }

    @Nested
    inner class ASetAndACard {

        @Test
        fun `a set lists its cards in their order, with picture, versions and prices`() {
            sync.sets(set("en/moss1"))
            sync.cards(
                card("en/moss1-001", more = arrayOf("position" to 3, "versions" to listOf("normal", "reverse"))),
                card("en/moss1-002", more = arrayOf("position" to 1, "name" to "Gravelit")),
                card("en/moss1-003", more = arrayOf("position" to 2, "name" to "Mossling")),
            )
            sync.images("large:en/moss1-001" to picture(300, 420))
            sync.prices(
                "2030-06-14",
                price("en/moss1-001", 120),
                price("en/moss1-001", null, "reverse", low = 5),
                price("en/moss1-002", 300),
            )
            sync.prices("2030-06-14", price("en/moss1-002", 250), source = "tcgplayer", currency = "USD")
            val browser = browser()

            val page = browser.page("/cards/en/set/moss1")
            assertThat(page.cardIds).containsExactly("en/moss1-002", "en/moss1-003", "en/moss1-001")
            assertThat(page.rows.drop(1).map { it[1] }).containsExactly("002", "003", "001")
            assertThat(page.row("001").joinToString(" ")).contains("Pebblit", "normal 1.20 EUR", "reverse 0.05 EUR")
            assertThat(page.row("002").joinToString(" ")).contains("Gravelit", "3.00 EUR", "2.50 USD")
            assertThat(page.pictures.single()).startsWith("/backoffice/cards/en/card/moss1-001/")
            assertThat(browser.get(page.pictures.single()).status).isEqualTo(200)
            assertThat(browser.page("/cards/en/set/moss1?show=no-picture").cardIds)
                .containsExactly("en/moss1-002", "en/moss1-003")
            assertThat(browser.page("/cards/en/set/moss1?show=no-price").cardIds).containsExactly("en/moss1-003")
            assertThat(browser.page("/cards/en/set/moss1?show=nonsense").cardIds).hasSize(3)
        }

        @Test
        fun `a card shows all there is about it`() {
            sync.sets(set("en/moss1", "series" to "Old Moss"))
            sync.cards(
                card(
                    "en/moss1-001",
                    more =
                        arrayOf(
                            "versions" to listOf("normal", "reverse"),
                            "names" to mapOf("ja" to "ペブリット"),
                            "illustrator" to "Ilse Invented",
                            "rarity" to "Scarce",
                            "category" to "Creature",
                            "extra" to mapOf("flavour" to "tastes of moss"),
                            "references" to
                                listOf(mapOf("source" to "cardmarket", "id" to "998877", "version" to "normal")),
                        ),
                ),
            )
            sync.images("large:en/moss1-001" to picture(300, 420))
            sync.prices("2030-06-14", price("en/moss1-001", 120, low = 50), price("en/moss1-001", 900, "holo"))
            val page = browser().page("/cards/en/card/moss1-001")

            assertThat(page.row("normal"))
                .anyMatch { "cardmarket" in it }
                .contains("1.20 EUR", "0.50 EUR")
                .anyMatch { it.startsWith("14 June 2030") }
            assertThat(page.row("holo")).contains("9.00 EUR", "–")
            assertThat(page.row("reverse").joinToString(" ")).containsIgnoringCase("price")
            assertThat(page.text).contains(
                "998877",
                "Name in Japanese ペブリット",
                "Ilse Invented",
                "Scarce",
                "Creature",
                "tastes of moss",
                "15 June 2030, 14:00",
            )
            assertThat(page.text).contains("300 × 420, PNG,").containsIgnoringCase("small")
            assertThat(page.pictures).isNotEmpty()
        }

        @Test
        fun `a removed card says so and still shows its picture`() {
            sync.sets(set("en/moss1"))
            sync.cards(card("en/moss1-001"))
            sync.images("large:en/moss1-001" to picture(300, 420))
            sync.cards(removed("en/moss1-001"))
            val browser = browser()
            val page = browser.page("/cards/en/card/moss1-001")
            assertThat(page.text).containsIgnoringCase("removed")
            assertThat(browser.get(page.pictures.single()).status).isEqualTo(200)
        }

        @Test
        fun `a price that is empty, or that no longer comes, doesn't count`() {
            sync.sets(set("en/moss1"))
            sync.cards(card("en/moss1-001"), card("en/moss1-002"), card("en/moss1-003"), card("en/moss1-004"))
            sync.prices(
                "2030-06-07",
                price("en/moss1-001", 100),
                price("en/moss1-002", 100),
                price("en/moss1-003", 100),
            )
            sync.prices("2030-06-08", price("en/moss1-002", 100))
            sync.prices("2030-06-14", price("en/moss1-003", null), price("en/moss1-004", 100))
            val browser = browser()

            assertThat(browser.page("/cards/en/card/moss1-001").text).contains("No newer price has come")
            assertThat(browser.page("/cards/en/card/moss1-002").text).doesNotContain("No newer price has come")
            assertThat(browser.page("/cards/en/card/moss1-003").text).contains("The source has no price now")
            assertThat(browser.page("/cards/en/set/moss1?show=no-price").cardIds)
                .containsExactly("en/moss1-001", "en/moss1-003")
            assertThat(browser.page("/cards/en/set/moss1").row("001").joinToString(" "))
                .contains("1.00 EUR", "7 June 2030")
        }
    }

    @Nested
    inner class WhatIsOdd {

        @Test
        fun `what isn't there is not found, as a page`() {
            library()
            val browser = browser()
            for (path in listOf(
                "/cards/xx",
                "/cards/nonsense!",
                "/cards/en/set/none",
                "/cards/en/card/none",
                "/cards/xx/card/moss1-001",
                "/cards/en/card/moss1-001/huge",
                "/cards/en/card/moss1-005/large",
                "/cards/en/card/none/small",
                "/missing/nothing",
                "/missing/nothing/csv",
            )) {
                val page = browser.get("/backoffice$path")
                assertThat(page.status).describedAs(path).isEqualTo(404)
                assertThat(page.html).describedAs(path).contains("<main")
            }
        }

        @Test
        fun `text from outside is only text`() {
            val bad = "<b>\"x\"&'y'</b> [[\${1+1}]] \${7*7}"
            sync.sets(set("en/moss1", "name" to bad, "series" to bad))
            sync.cards(
                card(
                    "en/moss1-001",
                    more =
                        arrayOf(
                            "name" to bad,
                            "versions" to listOf(bad),
                            "rarity" to bad,
                            "extra" to mapOf("note" to bad),
                        ),
                ),
            )
            val browser = browser()
            val series = browser.page("/cards/en").links.first { "series=" in it && "sort=" !in it }
            val pages =
                listOf(
                    browser.page("/cards/en"),
                    browser.get(series),
                    browser.page("/cards/en/set/moss1"),
                    browser.page("/cards/en/card/moss1-001"),
                    browser.page("/cards?q=${URLEncoder.encode(bad, "UTF-8")}"),
                    browser.page("/missing/pictures?show=sets"),
                    browser.page("/missing/prices?show=all"),
                )
            for (page in pages) {
                assertThat(page.status).isEqualTo(200)
                assertThat(page.html).doesNotContain("<b>", "</b>")
                assertThat(page.text).doesNotContain(" 49", "[[2]]")
            }
            for (page in pages.take(5)) assertThat(page.text).contains(bad)
            assertThat(pages[4].html).contains("value=\"&lt;b&gt;")
        }

        @Test
        fun `control characters in names don't break a page`() {
            sync.sets(set("en/moss1", "name" to "Moss\u0000Hollow", "series" to "Old\u0000Moss", "official" to 2))
            sync.cards(card("en/moss1-001", more = arrayOf("name" to "Peb\u0000blit")))
            val browser = browser()
            for (path in listOf(
                "/cards",
                "/cards/en",
                "/cards/en/set/moss1",
                "/cards/en/card/moss1-001",
                "/cards?q=peb",
                "/missing",
                "/missing/prices?show=all",
            )) {
                browser.page(path)
            }
        }

        @Test
        fun `cards with odd ids are reached by their links`() {
            val ids = listOf("en/odd-%3F", "en/odd-!", "en/odd-\"a\"&b#c+d", "ja/koke-ガ")
            sync.sets(set("en/odd"), set("ja/koke"))
            sync.cards(
                *ids
                    .mapIndexed { at, id ->
                        card(id, id.substringBefore('-'), "name" to "Odd $at", "position" to at)
                    }.toTypedArray(),
            )
            // A file name can't carry a quote, so that card has no picture.
            sync.images(*ids.filter { '"' !in it }.map { "large:$it" to picture(30, 42) }.toTypedArray()).saved()
            val browser = browser()
            val links =
                listOf("/cards/en/set/odd", "/cards/ja/set/koke").flatMap { set ->
                    browser
                        .page(set)
                        .links
                        .filter {
                            "/card/" in
                                it
                        }.distinct()
                }
            assertThat(links).hasSize(4)
            for ((at, link) in links.withIndex()) {
                val page = browser.get(link)
                assertThat(page.status).describedAs(link).isEqualTo(200)
                assertThat(page.text).describedAs(link).contains("Odd $at", ids[at])
                if ('"' in ids[at]) continue
                assertThat(page.pictures).describedAs(link).isNotEmpty()
                assertThat(browser.get(page.pictures.first()).status).describedAs(page.pictures.first()).isEqualTo(200)
            }
        }
    }
}
