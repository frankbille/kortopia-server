package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Csv
import dk.frankbille.kortopia.server.backoffice.cardIds
import dk.frankbille.kortopia.server.backoffice.row
import dk.frankbille.kortopia.server.backoffice.setIds
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.images
import dk.frankbille.kortopia.server.fixture.picture
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.web.util.HtmlUtils
import java.time.Duration

class MissingPageControllerTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun page(address: String) =
        browser.get("/backoffice/missing$address").also {
            assertThat(it.status).describedAs(address).isEqualTo(200)
        }

    /** The lines of a file below the header. */
    private fun lines(address: String): List<String> {
        val file = browser.get(address)
        assertThat(file.status).describedAs(address).isEqualTo(200)
        assertThat(file.html).startsWith("\uFEFF").endsWith("\r\n")
        return file.html
            .removeSuffix("\r\n")
            .split("\r\n")
            .drop(1)
    }

    private fun csv(
        kind: String,
        query: String = "",
    ) = lines("/backoffice/missing/$kind/csv$query").map {
        it.substringBefore(',')
    }

    private fun sets(vararg ids: String) = sync.sets(*ids.map { set(it) }.toTypedArray())

    private fun cards(vararg ids: String) = sync.cards(*ids.map { card(it) }.toTypedArray())

    private fun pictures(vararg ids: String) = sync.images(*ids.map { "large:$it" to picture(30, 42) }.toTypedArray())

    /**
     * `en/moss1` will have something for one of its two cards, `en/moss2` nothing, and nothing in Japanese has
     * anything.
     */
    private fun library() {
        sets("en/moss1", "en/moss2", "ja/koke1")
        cards("en/moss1-1", "en/moss1-2", "en/moss2-1", "en/moss2-2", "ja/koke1-1", "ja/koke1-2")
    }

    @Nested
    inner class WhatStandsOut {

        private fun nothingInJapanese(
            kind: String,
            words: String,
        ) {
            assertThat(page("/$kind").cardIds).containsExactly("en/moss1-2")
            assertThat(csv(kind)).containsExactly("en/moss1-2")
            assertThat(
                page("/$kind?show=all").cardIds,
            ).containsExactlyInAnyOrder("en/moss1-2", "en/moss2-1", "en/moss2-2", "ja/koke1-1", "ja/koke1-2")
            assertThat(
                page("/$kind?show=all&language=ja").cardIds,
            ).containsExactlyInAnyOrder("ja/koke1-1", "ja/koke1-2")

            val first = page("")
            assertThat(first.row("English").joinToString(" ")).doesNotContain(words)
            assertThat(first.row("Japanese").joinToString(" ")).contains(words)
            val whole = page("/$kind?show=sets")
            assertThat(whole.setIds).containsExactly("en/moss2")
            assertThat(csv(kind, "?show=sets")).containsExactly("en/moss2")
            val named =
                Regex(
                    "<a[^>]*href=\"([^\"]*)\"[^>]*>[^<]*in Japanese</a>",
                ).find(whole.html)!!.groupValues[1].let(HtmlUtils::htmlUnescape)
            assertThat(named).contains("show=sets", "language=ja")
            assertThat(browser.get(named).setIds).containsExactly("ja/koke1")
        }

        @Test
        fun `a missing picture stands out where others have one, and whole sets and languages are counted apart`() {
            library()
            pictures("en/moss1-1")
            nothingInJapanese("pictures", "No pictures yet")

            pictures("ja/koke1-1")
            assertThat(page("/pictures").cardIds).containsExactlyInAnyOrder("en/moss1-2", "ja/koke1-2")
            assertThat(page("").text).doesNotContain("No pictures yet")
            assertThat(page("/pictures?show=sets").text).doesNotContain("in Japanese")
        }

        @Test
        fun `a missing price stands out where others have one, and whole sets and languages are counted apart`() {
            library()
            sync.prices("2030-06-14", price("en/moss1-1", 100))
            nothingInJapanese("prices", "No prices yet")

            sync.prices("2030-06-14", price("ja/koke1-1", 100))
            assertThat(page("/prices").cardIds).containsExactlyInAnyOrder("en/moss1-2", "ja/koke1-2")
            assertThat(page("").text).doesNotContain("No prices yet")
        }

        @Test
        fun `a card that had a price stands out, and comes first with the day`() {
            sets("en/moss1", "en/lone", "ja/koke1")
            cards("en/moss1-1", "en/moss1-2", "en/lone-1", "ja/koke1-1")
            sync.prices("2030-06-11", price("en/lone-1", 100), price("ja/koke1-1", 100))
            sync.prices("2030-06-12", price("en/lone-1", 100), price("ja/koke1-1", 100))
            // The card that never had a price changed last.
            server.clock.forward(Duration.ofMinutes(1))
            sync.cards(card("en/moss1-2", more = arrayOf("name" to "Gravelit")))
            sync.prices("2030-06-14", price("en/moss1-1", 100), price("en/lone-1", null), price("ja/koke1-1", null))

            val list = page("/prices")
            assertThat(list.cardIds).containsExactlyInAnyOrder("en/lone-1", "ja/koke1-1", "en/moss1-2")
            assertThat(list.cardIds.last()).isEqualTo("en/moss1-2")
            assertThat(list.rows[1].joinToString(" ")).contains("2030-06-12")
            assertThat(list.rows.last().joinToString(" ")).contains("Never")
            assertThat(page("").row("Japanese").joinToString(" ")).doesNotContain("No prices yet")
        }

        @Test
        fun `a line without amounts for a card that never had a price isn't a lost price`() {
            sets("en/moss1", "ja/koke1")
            cards("en/moss1-1", "ja/koke1-1", "ja/koke1-2")
            sync.prices("2030-06-14", price("en/moss1-1", 100), price("ja/koke1-1", null), price("ja/koke1-2", null))

            assertThat(page("/prices").cardIds).isEmpty()
            assertThat(page("").row("Japanese").joinToString(" ")).contains("No prices yet")
        }

        @Test
        fun `a price that hasn't come for 7 days is lost, for 6 not yet`() {
            sets("en/a", "en/b", "en/c")
            cards("en/a-1", "en/b-1", "en/c-1")
            sync.prices("2030-06-07", price("en/a-1", 100))
            sync.prices("2030-06-08", price("en/b-1", 100))
            sync.prices("2030-06-14", price("en/c-1", 100))

            val list = page("/prices")
            assertThat(list.cardIds).containsExactly("en/a-1")
            assertThat(
                list.rows
                    .drop(1)
                    .single()
                    .joinToString(" "),
            ).contains("2030-06-07")
            assertThat(page("/prices?show=all").cardIds).containsExactly("en/a-1")
        }
    }

    @Nested
    inner class TheLists {

        /** The links of the first page that have a number, with that number. */
        private fun counted(): List<Pair<String, Int>> =
            Regex("<a[^>]*href=\"(/backoffice/missing/[^\"]*)\"[^>]*>([^<]*)</a>")
                .findAll(page("").html)
                .mapNotNull { link ->
                    Regex("\\d+").find(link.groupValues[2])?.let {
                        HtmlUtils.htmlUnescape(link.groupValues[1]) to
                            it.value.toInt()
                    }
                }.toList()

        @Test
        fun `sets without cards and removed cards are listed`() {
            sets("en/empty", "en/once", "en/full", "ja/koke1")
            cards("en/once-1", "en/full-1", "en/full-2")
            sync.cards(removed("en/once-1"), removed("en/full-2"))

            assertThat(page("/sets").setIds).containsExactlyInAnyOrder("en/empty", "en/once", "ja/koke1")
            assertThat(page("/sets?language=ja").setIds).containsExactly("ja/koke1")
            assertThat(csv("sets", "?language=en")).containsExactlyInAnyOrder("en/empty", "en/once")
            assertThat(page("/removed").cardIds).containsExactlyInAnyOrder("en/once-1", "en/full-2")
            assertThat(csv("removed")).containsExactlyInAnyOrder("en/once-1", "en/full-2")
            assertThat(page("/removed?language=ja").cardIds).isEmpty()
            assertThat(page("/pictures?show=all").cardIds).containsExactly("en/full-1")
        }

        @Test
        fun `what changed last comes first`() {
            sets("en/moss1")
            cards("en/moss1-1", "en/moss1-2", "en/moss1-3")
            server.clock.forward(Duration.ofMinutes(1))
            sync.cards(card("en/moss1-2", more = arrayOf("name" to "Gravelit")))
            server.clock.forward(Duration.ofMinutes(1))
            cards("en/moss1-4")
            for (kind in listOf(
                "pictures",
                "prices",
            )) {
                assertThat(
                    page("/$kind?show=all").cardIds,
                ).containsExactly("en/moss1-4", "en/moss1-2", "en/moss1-1", "en/moss1-3")
            }
        }

        @Test
        fun `the numbers on the first page are those of the lists`() {
            library()
            sets("en/empty")
            cards("en/moss1-3", "en/moss1-4")
            sync.cards(removed("en/moss1-4"))
            pictures("en/moss1-1")
            sync.prices("2030-06-12", price("ja/koke1-1", 100), price("en/moss1-1", 100))
            sync.prices("2030-06-13", price("ja/koke1-1", null))

            val links = counted()
            assertThat(links.map { it.first }).contains(
                "/backoffice/missing/pictures?language=en",
                "/backoffice/missing/pictures?show=sets&language=en",
                "/backoffice/missing/prices?language=ja",
                "/backoffice/missing/sets?language=en",
                "/backoffice/missing/removed?language=en",
            )
            for ((link, count) in links) {
                val address =
                    link.substringBefore('?') + "/csv" + if ('?' in link) "?${link.substringAfter('?')}" else ""
                assertThat(lines(address)).describedAs(link).hasSize(count)
            }
        }
    }

    @Nested
    inner class TheFile {

        @Test
        fun `a list is downloaded whole, with the same filters`() {
            sets("en/moss1", "ja/koke1")
            sync.cards(*(1..51).map { card("en/moss1-$it") }.toTypedArray(), card("ja/koke1-1"))
            val list = page("/pictures?show=all&language=en")
            assertThat(list.cardIds).hasSize(50)
            val next = list.links.single { "page=2" in it }
            assertThat(next).contains("show=all", "language=en")
            assertThat(browser.get(next).cardIds).hasSize(1)

            val address = list.links.single { "/csv" in it }
            assertThat(lines(address)).hasSize(51).allMatch { it.startsWith("en/") }
            val file = browser.get(address)
            assertThat(
                file.headers
                    .firstValue("Content-Type")
                    .get()
                    .lowercase(),
            ).startsWith("text/csv").contains("utf-8")
            assertThat(
                file.headers.firstValue("Content-Disposition").get(),
            ).isEqualTo("attachment; filename=\"kortopia-missing-pictures-all-en-2030-06-15.csv\"")
            assertThat(file.headers.firstValue("Cache-Control").get()).isEqualTo("no-store")
        }

        @Test
        fun `more cards than are read at a time are all in the file`() {
            sets("en/moss1")
            sync.cards(*(1..2100).map { card("en/moss1-$it") }.toTypedArray())
            for (kind in listOf(
                "pictures",
                "prices",
            )) {
                assertThat(csv(kind, "?show=all")).hasSize(2100).doesNotHaveDuplicates()
            }
        }

        @Test
        fun `names are harmless and whole in the file`() {
            val names =
                mapOf(
                    "=1+1" to "'=1+1",
                    "+1" to "'+1",
                    "-1" to "'-1",
                    "@sum" to "'@sum",
                    "\t=1" to "' =1",
                    "＝1" to "'＝1",
                    "Peb, \"b\"\r\nlit" to "\"Peb, \"\"b\"\" lit\"",
                    "ペブリット" to "ペブリット",
                    "苔精靈𠮷" to "苔精靈𠮷",
                )
            sets("en/moss1")
            sync.cards(
                *names.keys
                    .mapIndexed {
                        at,
                        name,
                        ->
                        card("en/moss1-$at", more = arrayOf("name" to name))
                    }.toTypedArray(),
            )
            val lines = lines("/backoffice/missing/pictures/csv?show=all")
            assertThat(lines).hasSize(names.size)
            for ((at, name) in names.values.withIndex()) {
                assertThat(
                    lines.single {
                        it.startsWith("en/moss1-$at,")
                    },
                ).contains(",$name,")
            }
        }

        @Test
        fun `a cell is only text`() {
            for (formula in listOf(
                "=a",
                "+a",
                "-a",
                "@a",
                "＝a",
                "＋a",
                "－a",
                "＠a",
                " =a",
            )) {
                assertThat(Csv.escapeCell(formula)).isEqualTo("'$formula")
            }
            assertThat(Csv.escapeCell("\t=a")).isEqualTo("' =a")
            assertThat(Csv.escapeCell("\ra")).isEqualTo(" a")
            assertThat(Csv.escapeCell("=a,\"b\"")).isEqualTo("\"'=a,\"\"b\"\"\"")
            assertThat(Csv.escapeCell("a;b")).isEqualTo("\"a;b\"")
            assertThat(Csv.escapeCell("a\r\nb\nc")).isEqualTo("a b c")
            assertThat(Csv.escapeCell("a=b - c")).isEqualTo("a=b - c")
            assertThat(Csv.escapeCell("")).isEmpty()
        }
    }
}
