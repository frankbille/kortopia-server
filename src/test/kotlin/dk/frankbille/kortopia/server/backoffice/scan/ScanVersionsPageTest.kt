package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.fixture.MOSSKIT
import dk.frankbille.kortopia.server.fixture.PEBBLIT
import dk.frankbille.kortopia.server.fixture.asked
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.gaveUp
import dk.frankbille.kortopia.server.fixture.sentReplay
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val NOTHING_YET = "There is nothing to compare yet."
private const val OLDER = "2.0 (31), 1,200 cards"
private const val NEWER = "2.1 (32), 1,200 cards"

class ScanVersionsPageTest {

    private val server get() = Backoffice.server
    private val phone by lazy { server.collector() }
    private val browser by lazy { Backoffice.signedIn() }

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        server.deliverScannedCards()
    }

    private fun page(query: String = "") = browser.get("/backoffice/scans/versions$query")

    private fun older(
        number: Int,
        vararg more: Pair<String, Any?>,
    ) = sentReplay(number, *more)

    private fun newer(
        number: Int,
        vararg more: Pair<String, Any?>,
    ) = sentReplay(number, "app" to "2.1 (32)", *more)

    /** The table of the two versions, without what became different. */
    private fun Page.compared() = rows.takeWhile { it.first() != "Before" }.drop(1)

    private fun Page.changed() = rows.dropWhile { it.first() != "Before" }.drop(1)

    /** Scans 1 to 3 are tried with both, scan 4 only with the newer and scan 5 only with the older. */
    private fun tried() {
        phone.send(*(1..5).map { confirmedScan(it, PEBBLIT) }.toTypedArray())
        phone.sendReplays(
            older(1),
            older(2, "card" to MOSSKIT),
            older(3, *gaveUp()),
            older(5, "card" to MOSSKIT),
        )
        server.clock.forward(Duration.ofMinutes(1))
        phone.sendReplays(newer(1), newer(2), newer(3, *asked(PEBBLIT)), newer(4, "card" to MOSSKIT))
    }

    @Test
    fun `without replays, or with one version, there is nothing to compare`() {
        assertThat(page().text).contains(NOTHING_YET)

        phone.send(confirmedScan(1, PEBBLIT))
        assertThat(page().text).contains(NOTHING_YET)

        phone.sendReplays(older(1))
        val one = page()

        assertThat(one.status).isEqualTo(200)
        assertThat(one.text).contains(NOTHING_YET)
        assertThat(one.rows).isEmpty()
    }

    @Test
    fun `only scans that both were tried on are counted`() {
        tried()

        val page = page()

        assertThat(page.text).contains("Both were tried on the same 3 scans of 1 different card .")
        assertThat(page.rows.first()).containsExactly("Share of these scans", OLDER, NEWER)
        assertThat(page.compared()).containsExactly(
            listOf("Right", "1 of 3", "2 of 3"),
            listOf("Wrong", "1 of 3", "0 of 3"),
            listOf("Asked", "0 of 3", "1 of 3"),
            listOf("Gave up", "1 of 3", "0 of 3"),
        )
        assertThat(page.changed()).containsExactly(listOf("Wrong", "Right", "1"), listOf("Gave up", "Asked", "1"))
        assertThat(page.text).contains("Too few to say much.").doesNotContain("%")
    }

    @Test
    fun `the two can be turned around`() {
        tried()
        val older = encoded("2.0 (31)~vision2-crop1/1200")

        val link = page().links.first { "newer=$older" in it }
        val turned = browser.get(link)

        assertThat(turned.rows.first()).containsExactly("Share of these scans", NEWER, OLDER)
        assertThat(turned.changed()).containsExactly(listOf("Right", "Wrong", "1"), listOf("Asked", "Gave up", "1"))
    }

    @Test
    fun `says when nothing became different`() {
        phone.send(confirmedScan(1, PEBBLIT))
        phone.sendReplays(older(1), newer(1))

        assertThat(page().text).contains("Nothing: all scans went the same way.")
    }

    @Test
    fun `says when the two were never tried on the same scans`() {
        phone.send(confirmedScan(1, PEBBLIT), confirmedScan(2, PEBBLIT))
        phone.sendReplays(older(1), newer(2))

        val page = page()

        assertThat(page.text).contains("These two were never tried on the same scans.")
        assertThat(page.rows).isEmpty()
    }

    @Test
    fun `shares are shown from 30 scans of 10 cards that both were tried on`() {
        val cards = server.deliverPebblits(10)
        phone.send(*confirmedScans(30, cards))
        val replays =
            (1..30).map { number ->
                val card = "card" to cards[(number - 1) % cards.size]
                older(number, card) to newer(number, card)
            }
        phone.sendReplays(*(replays.map { it.first } + replays.drop(1).map { it.second }).toTypedArray())

        assertThat(page().text).contains("the same 29 scans", "Too few to say much.").doesNotContain("%")

        phone.sendReplays(replays.first().second)
        val page = page()

        assertThat(page.text).contains("the same 30 scans of 10 different cards").doesNotContain("Too few")
        assertThat(page.compared()).containsExactly(listOf("Right", "100% 30 of 30", "100% 30 of 30"))
    }

    @Test
    fun `what isn't known in the address is left out`() {
        tried()
        val usual = page()

        for (query in listOf("?newer=nonsense", "?older=nonsense", "?newer=%3Czz%3E~&older=%27")) {
            val page = page(query)
            assertThat(page.status).describedAs(query).isEqualTo(200)
            assertThat(page.text).describedAs(query).isEqualTo(usual.text)
            assertThat(page.html).describedAs(query).doesNotContain("<zz")
        }
    }
}
