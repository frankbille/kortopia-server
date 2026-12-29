package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.cardIds
import dk.frankbille.kortopia.server.backoffice.setIds
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.net.URLEncoder

class CardSearchTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() = Backoffice.reset()

    private fun search(
        typed: String,
        more: String = "",
    ) = browser.get("/backoffice/cards?q=${URLEncoder.encode(typed, "UTF-8")}$more").also {
        assertThat(it.status).describedAs(typed).isEqualTo(200)
    }

    private fun found(
        typed: String,
        more: String = "",
    ) = search(typed, more).cardIds

    private fun cards() {
        sync.sets(
            set("en/moss1", "code" to "MOS"),
            set(
                "ja/koke1",
                "name" to "苔の谷",
                "names" to mapOf("en" to "Fern Valley"),
            ),
        )
        sync.cards(
            card("en/moss1-004", more = arrayOf("name" to "Pebblit", "printed" to "4/102")),
            card("en/moss1-014", more = arrayOf("name" to "Grévalin")),
            card(
                "en/moss1-040",
                more =
                    arrayOf(
                        "name" to "Gravelit",
                        "names" to mapOf("fr" to "Caillouvert", "zh-tw" to "苔精靈"),
                    ),
            ),
            card("ja/koke1-001", more = arrayOf("name" to "かめり")),
            card("ja/koke1-002", more = arrayOf("name" to "がめり")),
            card("ja/koke1-003", more = arrayOf("name" to "ペブリット")),
        )
    }

    @Nested
    inner class WhatIsFound {

        @Test
        fun `by part of a name, in any language, with or without accents`() {
            cards()
            for (typed in listOf(
                "pebb",
                "BBLI",
                "PeBbLiT",
            )) {
                assertThat(found(typed)).describedAs(typed).containsExactly("en/moss1-004")
            }
            for (typed in listOf(
                "Grévalin",
                "grevalin",
                "GRÉVALIN",
            )) {
                assertThat(found(typed)).describedAs(typed).containsExactly("en/moss1-014")
            }
            assertThat(found("caillou")).containsExactly("en/moss1-040")
            assertThat(found("苔精")).containsExactly("en/moss1-040")
            assertThat(found("ペブリ")).containsExactly("ja/koke1-003")
            assertThat(found("かめ")).containsExactly("ja/koke1-001")
            assertThat(found("がめ")).containsExactly("ja/koke1-002")
            assertThat(found("ＰＥＢＢＬＩＴ")).containsExactly("en/moss1-004")
            assertThat(found("ﾍﾟﾌﾞﾘｯﾄ")).containsExactly("ja/koke1-003")
        }

        @Test
        fun `by number, as a whole`() {
            cards()
            for (typed in listOf(
                "4",
                "004",
                "4/102",
                "004/102",
            )) {
                assertThat(found(typed)).describedAs(typed).containsExactly("en/moss1-004")
            }
            assertThat(found("40")).containsExactly("en/moss1-040")
        }

        @Test
        fun `by id or its beginning, and all words must match`() {
            cards()
            assertThat(found("en/moss1-014")).containsExactly("en/moss1-014")
            assertThat(found("moss1-014")).containsExactly("en/moss1-014")
            assertThat(found("en/moss1-0")).containsExactly("en/moss1-004", "en/moss1-014", "en/moss1-040")
            assertThat(found("koke1")).containsExactly("ja/koke1-001", "ja/koke1-002", "ja/koke1-003")
            assertThat(found("pebblit 4")).containsExactly("en/moss1-004")
            assertThat(found("pebblit 14")).isEmpty()
        }

        @Test
        fun `signs that mean something to a database are ordinary`() {
            val signs = listOf("%", "_", "\\", "'", "\"")
            sync.sets(set("en/moss1"))
            sync.cards(
                *(signs + "a")
                    .mapIndexed { at, sign ->
                        card(
                            "en/moss1-$at",
                            more =
                                arrayOf("name" to "Pe${sign}blit"),
                        )
                    }.toTypedArray(),
            )
            for ((at, sign) in signs.withIndex()) {
                assertThat(found(sign)).describedAs(sign).containsExactly("en/moss1-$at")
                assertThat(found("e${sign}b")).describedAs(sign).containsExactly("en/moss1-$at")
            }
        }

        @Test
        fun `a card with another name is found by the new one`() {
            cards()
            sync.cards(card("en/moss1-004", more = arrayOf("name" to "Mossling")))
            assertThat(found("mossling")).containsExactly("en/moss1-004")
            assertThat(found("pebblit")).isEmpty()
        }

        @Test
        fun `sets that match are listed too`() {
            cards()
            assertThat(search("hollow").setIds).containsExactly("en/moss1")
            assertThat(search("fern val").setIds).containsExactly("ja/koke1")
            assertThat(search("苔の").setIds).containsExactly("ja/koke1")
            assertThat(search("mos").setIds).containsExactly("en/moss1")
            assertThat(search("hollow", "&language=ja").setIds).isEmpty()
        }
    }

    @Nested
    inner class TheResult {

        @Test
        fun `in one language, the exact name first and what is removed last`() {
            sync.sets(set("en/moss1"), set("ja/koke1"))
            sync.cards(
                card("en/moss1-1", more = arrayOf("name" to "Pebblit ex")),
                card("en/moss1-2"),
                card("en/moss1-3"),
                card("ja/koke1-1", more = arrayOf("name" to "Big Pebblit")),
            )
            sync.cards(removed("en/moss1-2"))
            val page = search("pebblit")
            assertThat(page.cardIds).containsExactly("en/moss1-3", "en/moss1-1", "ja/koke1-1", "en/moss1-2")
            assertThat(page.rows.last().joinToString(" ")).containsIgnoringCase("removed")
            assertThat(page.rows[1].joinToString(" ")).doesNotContainIgnoringCase("removed")
            assertThat(found("pebblit", "&language=ja")).containsExactly("ja/koke1-1")
            assertThat(found("pebblit", "&language=nonsense")).hasSize(4)
        }

        @Test
        fun `only blanks shows the languages, and long texts are fine`() {
            cards()
            assertThat(search("   ").links).contains("/backoffice/cards/en", "/backoffice/cards/ja")
            assertThat(found("x".repeat(5000))).isEmpty()
            assertThat(found((1..50).joinToString(" ") { "pebblit" })).containsExactly("en/moss1-004")
            search((1..50).joinToString(" ") { "w$it" })
        }

        @Test
        fun `the pages of what was found keep what was asked`() {
            sync.sets(set("en/moss1"), set("ja/koke1"))
            sync.cards(*(1..51).map { card("en/moss1-$it") }.toTypedArray())
            sync.cards(card("ja/koke1-1"))
            val first = search("pebblit", "&language=en")
            assertThat(first.cardIds).hasSize(50)
            val next = first.links.single { "page=2" in it }
            assertThat(next).contains("q=pebblit", "language=en")
            assertThat(browser.get(next).cardIds).hasSize(1).allMatch { it.startsWith("en/") }
        }
    }
}
