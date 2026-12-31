package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.fixture.MOSSKIT
import dk.frankbille.kortopia.server.fixture.OTHER_PEBBLIT
import dk.frankbille.kortopia.server.fixture.PEBBLIT
import dk.frankbille.kortopia.server.fixture.asked
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.considered
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.gaveUp
import dk.frankbille.kortopia.server.fixture.sentScan
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class ScanLimitsPageTest {

    private val server get() = Backoffice.server
    private val phone by lazy { server.collector() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        server.deliverScannedCards()
    }

    private fun page(query: String = "") = browser.get("/backoffice/scans/limits$query")

    /** An answer by the picture that was this alike, with the next card so much alike. */
    private fun byPicture(
        number: Int,
        similarity: Double,
        isRight: Boolean,
        next: Double? = null,
        vararg more: Pair<String, Any?>,
    ) = sentScan(
        number,
        "rule" to "artwork",
        "considered" to
            considered(*listOfNotNull(PEBBLIT to similarity, next?.let { MOSSKIT to it }).toTypedArray()),
        "truth" to "corrected",
        "rightCard" to if (isRight) PEBBLIT else MOSSKIT,
        *more,
    )

    @Nested
    inner class TheAnswers {

        @Test
        fun `shows what was right and wrong by how alike it was, and what a limit would have done`() {
            server.sync().cards(card("en/moss1-004", more = arrayOf("printed" to "001/050")))
            phone.send(
                byPicture(1, 0.71, isRight = false),
                byPicture(2, 0.75, isRight = true),
                byPicture(3, 0.81, isRight = true),
                // None of these is in it: the same picture, nothing said, and another rule.
                sentScan(
                    4,
                    "rule" to "artwork",
                    "considered" to considered(PEBBLIT to 0.5),
                    "truth" to "corrected",
                    "rightCard" to "en/moss1-004",
                ),
                sentScan(5, "rule" to "artwork", "considered" to considered(PEBBLIT to 0.9)),
                confirmedScan(6, PEBBLIT, "considered" to considered(PEBBLIT to 0.6)),
            )

            val page = page()

            assertThat(page.text).contains(
                "From 2 right answers and 1 wrong one by this rule.",
                "1 more is left out, as the two cards have the same picture. Together they are of 3 different cards.",
                "Too few to move a limit by.",
            )
            assertThat(page.lines).containsExactly(
                listOf("0.70 The limit now", "0", "1", "0", "0"),
                listOf("0.72", "0", "0", "0", "1"),
                listOf("0.74", "1", "0", "0", "1"),
                listOf("0.76", "0", "0", "1", "1"),
                listOf("0.78", "0", "0", "1", "1"),
                listOf("0.80", "1", "0", "1", "1"),
            )
            assertThat(page.text).doesNotContain("%")
        }

        @Test
        fun `a value on a step belongs to the line that starts there`() {
            phone.send(
                byPicture(1, 0.70, isRight = true),
                byPicture(2, 0.7199, isRight = true),
                byPicture(3, 0.72, isRight = false),
            )

            assertThat(page().lines).containsExactly(
                listOf("0.70 The limit now", "2", "0", "0", "0"),
                listOf("0.72", "0", "1", "2", "0"),
            )
        }

        @Test
        fun `what is below the lowest or above the highest step is one line each`() {
            phone.send(byPicture(1, 0.12, isRight = false), byPicture(2, 0.99, isRight = true))

            val lines = page().lines

            assertThat(lines.first()).containsExactly("Under 0.40", "0", "1", "–", "–")
            assertThat(lines[1]).containsExactly("0.40", "0", "0", "0", "1")
            assertThat(lines.last()).containsExactly("0.98 and more", "1", "0", "0", "1")
        }

        @Test
        fun `shows how far ahead of the next card the answer was`() {
            phone.send(
                byPicture(1, 0.71, isRight = false, next = 0.69),
                byPicture(2, 0.75, isRight = true, next = 0.70),
                byPicture(3, 0.81, isRight = true, next = 0.90),
            )

            assertThat(page("?measure=ahead").lines).containsExactly(
                listOf("Under 0.00", "1", "0", "–", "–"),
                listOf("0.00", "0", "0", "1", "0"),
                listOf("0.01", "0", "0", "1", "0"),
                listOf("0.02", "0", "1", "1", "0"),
                listOf("0.03", "0", "0", "1", "1"),
                listOf("0.04", "0", "0", "1", "1"),
                listOf("0.05 The limit now", "1", "0", "1", "1"),
            )
        }

        @Test
        fun `shows how many frames it took`() {
            phone.send(
                byPicture(1, 0.71, isRight = false, more = arrayOf("frames" to 3)),
                byPicture(2, 0.75, isRight = true, more = arrayOf("frames" to 4)),
                byPicture(3, 0.81, isRight = true, more = arrayOf("frames" to 6)),
            )

            val page = page("?measure=frames")

            assertThat(page.lines).containsExactly(
                listOf("3", "0", "1", "0", "0"),
                listOf("4 The limit now", "1", "0", "0", "1"),
                listOf("5", "0", "0", "1", "1"),
                listOf("6", "1", "0", "1", "1"),
            )
            assertThat(page.text).contains("With more frames, a right answer isn't always lost")
        }

        @Test
        fun `only the picture rule has a limit to mark, and each rule has its own answers`() {
            phone.send(
                byPicture(1, 0.71, isRight = true),
                confirmedScan(2, PEBBLIT, "considered" to considered(PEBBLIT to 0.70)),
            )

            val number = page("?rule=number")

            assertThat(number.lines).containsExactly(listOf("0.70", "1", "0", "0", "0"))
            assertThat(number.text).contains("From 1 right answer and 0 wrong ones").doesNotContain("0.70 The limit")
            assertThat(page().lines.single().first()).isEqualTo("0.70 The limit now")
        }

        @Test
        fun `shares are shown from 30 right ones and 10 wrong ones of 10 cards`() {
            val cards = server.deliverPebblits(10)
            val right =
                (1..30).map {
                    val card = cards[it % cards.size]
                    confirmedScan(it, card, "rule" to "artwork", "considered" to considered(card to 0.75))
                }
            val wrong = (31..40).map { byPicture(it, 0.71, isRight = false) }
            phone.send(*(right.drop(1) + wrong.drop(1)).toTypedArray())

            assertThat(page().text).contains("Too few to move a limit by.").doesNotContain("%")

            phone.send(right.first(), wrong.first())
            val page = page()

            assertThat(page.text).doesNotContain("Too few to move a limit by.")
            assertThat(page.lines).containsExactly(
                listOf("0.70 The limit now", "0", "10", "0 0%", "0 0%"),
                listOf("0.72", "0", "0", "0 0%", "10 100%"),
                listOf("0.74", "30", "0", "0 0%", "10 100%"),
            )
        }
    }

    @Test
    fun `many scans of two cards are still too few`() {
        val right = (1..30).map { byPicture(it, 0.75, isRight = true) }
        val wrong = (31..40).map { byPicture(it, 0.71, isRight = false) }
        phone.send(*(right + wrong).toTypedArray())

        assertThat(page().text).contains("Too few to move a limit by.").doesNotContain("%")
    }

    @Nested
    inner class WhereItAsked {

        private fun askedScan(
            number: Int,
            vararg alike: Pair<String, Double>,
        ) = sentScan(
            number,
            *asked(PEBBLIT, MOSSKIT),
            "considered" to considered(*alike),
            "truth" to "confirmed",
            "rightCard" to PEBBLIT,
        )

        @Test
        fun `shows what a looser limit would have answered`() {
            phone.send(
                askedScan(1, PEBBLIT to 0.75, MOSSKIT to 0.60),
                askedScan(2, MOSSKIT to 0.80, PEBBLIT to 0.70),
                sentScan(3, *asked(OTHER_PEBBLIT), "considered" to considered(OTHER_PEBBLIT to 0.5)),
            )

            val page = page()

            assertThat(page.text).contains(
                "Where it asked",
                "Here the scanner asked. In 1 of them the most alike card was the right one, and in 1 it wasn't. " +
                    "Together they are of 1 different card.",
                "Limit here: right gained",
            )
            assertThat(page.lines).containsExactly(
                listOf("0.74", "1", "0", "1", "1"),
                listOf("0.76", "0", "0", "0", "1"),
                listOf("0.78", "0", "0", "0", "1"),
                listOf("0.80", "0", "1", "0", "1"),
            )
        }

        @Test
        fun `says that the app gives no frames for a question`() {
            phone.send(askedScan(1, PEBBLIT to 0.75))

            val page = page("?measure=frames")

            assertThat(page.status).isEqualTo(200)
            assertThat(page.text).contains("It is only known how many frames it took when the scanner answered.")
        }

        @Test
        fun `says when it is known of none of the questions which card it was`() {
            phone.send(sentScan(1, *asked(PEBBLIT), "considered" to considered(PEBBLIT to 0.75)))

            val page = page()

            assertThat(page.status).isEqualTo(200)
            assertThat(page.text).contains("None of them says this.")
        }

        @Test
        fun `is a choice beside the rules`() {
            phone.send(byPicture(1, 0.75, isRight = true), askedScan(2, PEBBLIT to 0.75))

            val byPicture = page()
            assertThat(byPicture.text).contains("From 1 right answer")
            val link = byPicture.links.single { "rule=it-asked" in it && "measure" !in it }
            assertThat(browser.get(link).text).contains("Here the scanner asked.")
        }
    }

    @Test
    fun `says when nothing is said about any answer by a rule`() {
        phone.send(sentScan(1, "considered" to considered(PEBBLIT to 0.75)))

        val page = page()

        assertThat(page.status).isEqualTo(200)
        assertThat(page.text).contains("None of them says this.")
    }

    @Test
    fun `with no rule and no question there is nothing to show`() {
        assertThat(page().text).contains("Nobody has sent any scans that show this yet.")

        phone.send(sentScan(1, *gaveUp()))

        assertThat(page().text).contains("Nobody has sent any scans that show this yet.")
    }

    @Test
    fun `can be narrowed to one version of the app`() {
        phone.send(
            byPicture(1, 0.71, isRight = true),
            byPicture(2, 0.75, isRight = true, more = arrayOf("app" to "1.5 (28)")),
        )

        assertThat(page().lines).hasSize(3)
        assertThat(page("?app=${encoded("1.5 (28)")}").lines).containsExactly(listOf("0.74", "1", "0", "0", "0"))
    }

    @Test
    fun `what isn't known in the address is left out`() {
        phone.send(byPicture(1, 0.71, isRight = true))
        val usual = page()

        for (query in listOf("?rule=colour", "?measure=weight", "?app=9.9", "?rule=it-asked&measure=%3Czz%3E")) {
            val page = page(query)
            assertThat(page.status).describedAs(query).isEqualTo(200)
            assertThat(page.text).describedAs(query).isEqualTo(usual.text)
            assertThat(page.html).describedAs(query).doesNotContain("<zz")
        }
    }
}
