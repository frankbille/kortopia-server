package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.backoffice.cardIds
import dk.frankbille.kortopia.server.fixture.MOSSKIT
import dk.frankbille.kortopia.server.fixture.OTHER_PEBBLIT
import dk.frankbille.kortopia.server.fixture.PEBBLIT
import dk.frankbille.kortopia.server.fixture.asked
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.considered
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.sentScan
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ON_A_PAGE = 25

class ScanMixedUpPageTest {

    private val server get() = Backoffice.server
    private val phone by lazy { server.collector() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        server.deliverScannedCards()
    }

    private fun page(query: String = "") = browser.get("/backoffice/scans/mixed-up$query")

    /** The scanner said [said], and it was [was]. */
    private fun mistaken(
        number: Int,
        said: String,
        was: String,
        vararg more: Pair<String, Any?>,
    ) = sentScan(number, "card" to said, "truth" to "corrected", "rightCard" to was, *more)

    /** The two numbers on each line: answered with the other, and asked. */
    private val Page.counts get() = lines.map { it.drop(1) }

    @Test
    fun `without mistakes there are no pairs`() {
        phone.send(confirmedScan(1, PEBBLIT), sentScan(2, "truth" to "wrong"))

        val page = page()

        assertThat(page.status).isEqualTo(200)
        assertThat(page.text).contains("From 2 scans of 1 different card .", "No cards were mixed up.")
        assertThat(page.rows).isEmpty()
    }

    @Test
    fun `a pair is the same whichever was the right one, and asking is counted by itself`() {
        phone.send(
            mistaken(1, PEBBLIT, MOSSKIT),
            mistaken(2, MOSSKIT, PEBBLIT),
            sentScan(
                3,
                *asked(PEBBLIT, MOSSKIT),
                "considered" to considered(PEBBLIT to 0.9, MOSSKIT to 0.8),
                "truth" to "confirmed",
                "rightCard" to PEBBLIT,
            ),
            confirmedScan(4, PEBBLIT),
            sentScan(5, "truth" to "wrong"),
        )

        val page = page()

        assertThat(page.counts).containsExactly(listOf("2", "1"))
        assertThat(page.lines.single().first())
            .isEqualTo("None Pebblit 001 · Moss Hollow · English None Mosskit 003 · Moss Hollow · English")
        assertThat(page.cardIds).containsExactly("en/moss1-001", "en/moss1-003")
        assertThat(page.text).contains("Each pair has been seen less than 5 times.")
    }

    @Test
    fun `pairs with the same picture are marked, and can be chosen or left out`() {
        server.sync().cards(card("en/moss1-004", more = arrayOf("printed" to "001/050")))
        phone.send(
            mistaken(1, PEBBLIT, "en/moss1-004"),
            mistaken(2, PEBBLIT, "en/moss1-004"),
            mistaken(3, PEBBLIT, MOSSKIT),
        )

        val all = page()
        assertThat(all.counts).containsExactly(listOf("2", "0"), listOf("1", "0"))
        assertThat(all.lines[0].first()).endsWith("The same picture")
        assertThat(all.lines[1].first()).doesNotContain("The same picture")
        assertThat(all.links).contains(
            "/backoffice/scans/mixed-up?pictures=same",
            "/backoffice/scans/mixed-up?pictures=different",
        )

        assertThat(page("?pictures=same").counts).containsExactly(listOf("2", "0"))
        assertThat(page("?pictures=different").counts).containsExactly(listOf("1", "0"))
        assertThat(page("?pictures=nonsense").text).isEqualTo(all.text)
    }

    @Test
    fun `can be narrowed to one version of the app`() {
        phone.send(mistaken(1, PEBBLIT, MOSSKIT), mistaken(2, PEBBLIT, OTHER_PEBBLIT, "app" to "1.5 (28)"))

        assertThat(page().counts).hasSize(2)
        val one = page("?app=${encoded("1.5 (28)")}")
        assertThat(one.cardIds).containsExactly("en/moss1-001", "en/moss1-002")
        assertThat(one.text).contains("From 1 scan of 1 different card .")
    }

    @Test
    fun `many pairs are shown a page at a time`() {
        val cards = server.deliverPebblits(ON_A_PAGE + 1)
        phone.send(*cards.mapIndexed { index, card -> mistaken(index + 1, PEBBLIT, card) }.toTypedArray())

        val first = page("?pictures=different")
        assertThat(first.lines).hasSize(ON_A_PAGE)
        assertThat(first.text).contains("Page 1 of 2 · 26 in total")
        val next = first.links.single { "page=2" in it }
        assertThat(next).contains("pictures=different")
        val second = browser.get(next)
        assertThat(second.lines).hasSize(1)
        assertThat((first.cardIds + second.cardIds).distinct()).hasSize(ON_A_PAGE + 2)

        for (query in listOf("?page=0", "?page=abc", "?page=-3")) {
            assertThat(page(query).text).describedAs(query).contains("Page 1 of 2")
        }
        assertThat(page("?page=999").text).contains("Page 2 of 2")
    }
}
