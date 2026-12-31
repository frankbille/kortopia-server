package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.row
import dk.frankbille.kortopia.server.backoffice.setIds
import dk.frankbille.kortopia.server.fixture.MOSSKIT
import dk.frankbille.kortopia.server.fixture.OTHER_PEBBLIT
import dk.frankbille.kortopia.server.fixture.PEBBLIT
import dk.frankbille.kortopia.server.fixture.asked
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.considered
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.gaveUp
import dk.frankbille.kortopia.server.fixture.refusedScans
import dk.frankbille.kortopia.server.fixture.scanId
import dk.frankbille.kortopia.server.fixture.scans
import dk.frankbille.kortopia.server.fixture.sentScan
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

private const val SPLITS = 4

class ScanOverviewPageTest {

    private val server get() = Backoffice.server
    private val phone by lazy { server.collector() }
    private val browser by lazy { Backoffice.signedIn() }
    private val splits = listOf("", "?by=language", "?by=set", "?by=device")

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        server.deliverScannedCards()
    }

    private fun page(query: String = "") = browser.get("/backoffice/scans$query")

    private fun truth(card: String) = arrayOf("truth" to "corrected", "rightCard" to card)

    @Nested
    inner class TheNumbers {

        @Test
        fun `before anything is sent it says so`() {
            val page = page()

            assertThat(page.status).isEqualTo(200)
            assertThat(page.text).contains("Nobody has sent any scans yet.")
            assertThat(page.text).doesNotContain("Too few", "Split by", "Receiving is turned off", "%")
        }

        @Test
        fun `counts what was right, the same picture, wrong, asked and given up`() {
            server.sync().cards(card("en/moss1-004", more = arrayOf("printed" to "001/050")))
            phone.send(
                confirmedScan(1, PEBBLIT),
                confirmedScan(2, PEBBLIT),
                sentScan(3, *truth(MOSSKIT)),
                sentScan(4, *truth("en/moss1-004")),
                sentScan(
                    5,
                    *asked(PEBBLIT, OTHER_PEBBLIT),
                    "considered" to considered(PEBBLIT to 0.8, OTHER_PEBBLIT to 0.7),
                    "truth" to "confirmed",
                    "rightCard" to PEBBLIT,
                ),
                sentScan(6, *gaveUp()),
                sentScan(7),
            )

            assertThat(page().text)
                .contains(
                    "From 7 scans of 3 different cards .",
                    "For 4 of them the scanner answered and we know if it was right. They are of 3 different cards.",
                    "Right 2 of 4 known answers Same picture 1 of 4 known answers Wrong 1 of 4 known answers " +
                        "Asked 1 of 7 scans Gave up 1 of 7 scans",
                    "Where it asked and we know the card, the right one was the most alike in 1 of 1.",
                )
        }

        @Test
        fun `a scan about which nothing is said is neither right nor among the known answers`() {
            phone.send(sentScan(1), sentScan(2))

            val page = page()

            assertThat(page.text).contains(
                "From 2 scans of 1 different card .",
                "For 0 of them",
                "Right 0 of 0 known answers Same picture 0 of 0 known answers Wrong 0 of 0 known answers",
                "Asked 0 of 2 scans",
            )
            assertThat(page.row("Number and picture"))
                .containsExactly("Number and picture 2 scans of 1 card", "–", "–", "–", "–")
        }

        @Test
        fun `says how often the right one wasn't considered where it asked`() {
            phone.send(
                sentScan(1, *asked(OTHER_PEBBLIT), *truth(PEBBLIT)),
                sentScan(2, *asked(OTHER_PEBBLIT)),
            )

            assertThat(page().text)
                .contains("the right one was the most alike in 0 of 1, and not considered at all in 1.")
        }
    }

    @Nested
    inner class Shares {

        private fun assertNoShares() {
            for (split in splits) {
                val page = page(split)
                assertThat(page.status).describedAs(split).isEqualTo(200)
                assertThat(page.text).describedAs(split).doesNotContain("%")
            }
            assertThat(page().text).contains("Too few to say much.")
        }

        @Test
        fun `29 scans of 10 cards are too few`() {
            phone.send(*confirmedScans(29, server.deliverPebblits(10)))

            assertNoShares()
            assertThat(page().text).contains("Right 29 of 29 known answers", "Gave up 0 of 29 scans")
        }

        @Test
        fun `30 scans of 9 cards are too few`() {
            phone.send(*confirmedScans(30, server.deliverPebblits(9)))

            assertNoShares()
            assertThat(page().text).contains("Right 30 of 30 known answers", "Asked 0 of 30 scans")
        }

        @Test
        fun `30 scans of 10 cards are enough`() {
            phone.send(*confirmedScans(30, server.deliverPebblits(10)))

            val page = page()

            assertThat(page.text).doesNotContain("Too few").contains(
                "Right 100% 30 of 30 known answers",
                "Wrong 0% 0 of 30 known answers",
                "Gave up 0% 0 of 30 scans",
            )
            assertThat(page.row("Number and picture")).containsExactly(
                "Number and picture 30 scans of 10 cards",
                "100% 30 of 30",
                "0% 0 of 30",
                "0% 0 of 30",
                "0% 0 of 30",
            )
            assertThat(page("?by=device").row("iPhone18,1")).containsExactly(
                "iPhone18,1 30 scans of 10 cards",
                "100% 30 of 30",
                "0% 0 of 30",
                "0% 0 of 30",
                "0% 0 of 30",
                "0% 0 of 30",
            )
        }

        @Test
        fun `answers that nothing is said about don't make enough to say a share of the right ones`() {
            val cards = server.deliverPebblits(10)
            phone.send(*confirmedScans(29, cards), sentScan(30, "card" to cards[0]))

            assertThat(page().text)
                .contains("Right 29 of 29 known answers", "Asked 0% 0 of 30 scans", "Too few to say much.")
        }
    }

    @Nested
    inner class SplitBy {

        @Test
        fun `splits by the rule, also one that the server doesn't know`() {
            phone.send(
                confirmedScan(1, PEBBLIT),
                confirmedScan(2, PEBBLIT, "numbers" to listOf("002/050")),
                confirmedScan(3, PEBBLIT, "rule" to "artwork"),
                confirmedScan(4, PEBBLIT, "rule" to "numberOnly"),
                sentScan(5, "rule" to "stampOfMoss", *truth(MOSSKIT)),
                sentScan(6, *gaveUp()),
            )

            val page = page()

            assertThat(page.status).isEqualTo(200)
            assertThat(page.lines).containsExactlyInAnyOrder(
                listOf("Number and picture 2 scans of 1 card", "2 of 2", "0 of 2", "0 of 2", "1 of 2"),
                listOf("Picture 1 scan of 1 card", "1 of 1", "0 of 1", "0 of 1", "0 of 1"),
                listOf("Only the number 1 scan of 1 card", "1 of 1", "0 of 1", "0 of 1", "0 of 1"),
                listOf("stampOfMoss 1 scan of 1 card", "0 of 1", "0 of 1", "1 of 1", "0 of 1"),
            )
        }

        @Test
        fun `HTML gets in nowhere, so it can't get onto the page`() {
            val nasty = "<zz>"
            val answer =
                phone.scans(
                    sentScan(1, "rule" to nasty),
                    sentScan(2, "device" to nasty),
                    sentScan(3, "app" to nasty),
                    sentScan(4, "system" to nasty),
                    sentScan(5, "data" to nasty),
                    wrong = true,
                )

            assertThat(answer.refusedScans().map { it.first }).containsExactly(*(1..5).map(::scanId).toTypedArray())
            for (split in splits) assertThat(page(split).html).describedAs(split).doesNotContain("<zz")
        }

        @Test
        fun `splits by language, set and device`() {
            val sync = server.sync()
            sync.sets(set("ja/koke1", "name" to "Fern Field"))
            sync.cards(card("ja/koke1-001"))
            phone.send(
                confirmedScan(1, PEBBLIT),
                sentScan(2, *truth(MOSSKIT)),
                sentScan(3, "card" to MOSSKIT),
                confirmedScan(4, "ja/koke1-001", "device" to "iPad16,3"),
                sentScan(5, *gaveUp()),
            )

            val languages = page("?by=language")
            assertThat(languages.row("English")).containsExactly(
                "English 3 scans of 2 cards",
                "1 of 2",
                "0 of 2",
                "1 of 2",
                "0 of 3",
                "0 of 3",
            )
            assertThat(languages.row("Japanese"))
                .containsExactly("Japanese 1 scan of 1 card", "1 of 1", "0 of 1", "0 of 1", "0 of 1", "0 of 1")
            assertThat(languages.row("No card to go by"))
                .containsExactly("No card to go by 1 scan of 0 cards", "–", "–", "–", "0 of 1", "1 of 1")
            assertThat(languages.links).contains("/backoffice/cards/en", "/backoffice/cards/ja")

            val sets = page("?by=set")
            assertThat(sets.row("Moss Hollow").first()).isEqualTo("Moss Hollow en/moss1 3 scans of 2 cards")
            assertThat(sets.row("Fern Field").first()).isEqualTo("Fern Field ja/koke1 1 scan of 1 card")
            assertThat(sets.row("No card to go by").first()).isEqualTo("No card to go by 1 scan of 0 cards")
            assertThat(sets.setIds).containsExactlyInAnyOrder("en/moss1", "ja/koke1")

            assertThat(page("?by=device").lines.map { it.first() })
                .containsExactly("iPhone18,1 4 scans of 2 cards", "iPad16,3 1 scan of 1 card")
        }

        @Test
        fun `can be narrowed to one version of the app`() {
            phone.send(
                confirmedScan(1, PEBBLIT),
                confirmedScan(2, PEBBLIT),
                sentScan(3, "app" to "1.5 (28)", "rule" to "artwork", *truth(MOSSKIT)),
            )
            val newer = "app=${encoded("1.5 (28)")}"

            val all = page()
            assertThat(all.html).contains("Version of the app")
            assertThat(all.text).contains("From 3 scans", "Right 2 of 3 known answers")
            assertThat(all.links.filter { newer in it }).isNotEmpty()

            val one = page("?$newer")
            assertThat(one.text).contains("From 1 scan", "Right 0 of 1 known answers", "Wrong 1 of 1 known answers")
            assertThat(one.lines.map { it.first() }).containsExactly("Picture 1 scan of 1 card")
            assertThat(one.links.filter { "by=" in it }).hasSize(SPLITS - 1).allMatch { newer in it }
        }

        @Test
        fun `there is no choice of app with only one version`() {
            phone.send(sentScan(1))

            assertThat(page().html).doesNotContain("Version of the app")
        }

        @Test
        fun `what isn't known in the address is left out`() {
            phone.send(confirmedScan(1, PEBBLIT), confirmedScan(2, PEBBLIT, "app" to "1.5 (28)"))
            val usual = page()

            for (query in listOf("?by=colour", "?app=9.9", "?app=%3Czz%3E&by=%27&page=abc", "?page=99999999999")) {
                val page = page(query)
                assertThat(page.status).describedAs(query).isEqualTo(200)
                assertThat(page.text).describedAs(query).isEqualTo(usual.text)
                assertThat(page.html).describedAs(query).doesNotContain("<zz")
            }
        }
    }
}
