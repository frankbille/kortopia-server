package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.fixture.PEBBLIT
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.scanRow
import dk.frankbille.kortopia.server.fixture.scans
import dk.frankbille.kortopia.server.fixture.sentScan
import dk.frankbille.kortopia.server.fixture.taken
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Scans are judged by the card as corrected, not by what the source delivered. */
class CardCorrectionScanTest {

    private val server get() = Backoffice.server

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        server.deliverScannedCards()
    }

    private fun send(vararg scans: Map<String, Any?>) = server.signedIn("mira").scans(*scans).taken()

    private fun browser() = Backoffice.signedIn()

    /** The form on the card page, with the fields as the page has them, changed by [change]. */
    private fun Browser.form(
        address: String,
        vararg change: Pair<String, String>,
    ): Map<String, String> {
        val page = get(address)
        assertThat(page.status).describedAs(page.text).isEqualTo(200)
        val form = page.form("$address/corrections").toMutableMap()
        form.putAll(change)
        return form
    }

    private fun Browser.correct(
        address: String,
        vararg change: Pair<String, String>,
    ) = post("$address/corrections", form(address, *change))

    @Test
    fun `the number read is judged by the printed number as corrected`() {
        val saved = browser().correct("/backoffice/cards/en/card/moss1-001", "printed" to "007/050")
        assertThat(saved.status).describedAs(saved.text).isEqualTo(303)

        send(
            sentScan(1, "truth" to "confirmed", "rightCard" to PEBBLIT, "numbers" to listOf("007/050")),
            sentScan(2, "truth" to "confirmed", "rightCard" to PEBBLIT, "numbers" to listOf("001/050")),
        )

        assertThat(server.scanRow(1)).containsEntry("number_reading", "RIGHT")
        assertThat(server.scanRow(2)).containsEntry("number_reading", "OTHER")
    }

    @Test
    fun `two cards made alike by a correction are the same picture`() {
        val other = "en/moss1-004"
        server.sync().cards(card(other, more = arrayOf("printed" to "004/050")))
        val address = "/backoffice/cards/en/card/moss1-004"

        // As delivered they only share the name, so this is not the same picture.
        send(sentScan(1, "truth" to "corrected", "rightCard" to other))
        assertThat(server.scanRow(1))
            .containsEntry("outcome", "WRONG")
            .containsEntry("same_picture", false)

        val saved = browser().correct(address, "printed" to "001/050")
        assertThat(saved.status).describedAs(saved.text).isEqualTo(303)

        send(sentScan(2, "truth" to "corrected", "rightCard" to other))
        assertThat(server.scanRow(2))
            .containsEntry("outcome", "SAME_PICTURE")
            .containsEntry("same_picture", true)
            .containsEntry("mixed_card_id", PEBBLIT)
    }
}
