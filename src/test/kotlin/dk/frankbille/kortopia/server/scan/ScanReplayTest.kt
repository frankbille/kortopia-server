package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.OTHER_PEBBLIT
import dk.frankbille.kortopia.server.fixture.PEBBLIT
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.refusedScans
import dk.frankbille.kortopia.server.fixture.replayRows
import dk.frankbille.kortopia.server.fixture.replays
import dk.frankbille.kortopia.server.fixture.scanId
import dk.frankbille.kortopia.server.fixture.scanRows
import dk.frankbille.kortopia.server.fixture.scans
import dk.frankbille.kortopia.server.fixture.sentReplay
import dk.frankbille.kortopia.server.fixture.sentScan
import dk.frankbille.kortopia.server.fixture.taken
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

class ScanReplayTest {

    private val server = Server.shared

    @BeforeEach
    fun reset() {
        server.reset()
        server.deliverScannedCards()
    }

    private val confirmed = sentScan(1, "truth" to "confirmed", "rightCard" to PEBBLIT)

    @Test
    fun `is kept beside the scan, which isn't changed`() {
        val phone = server.signedIn("mira")
        phone.scans(confirmed).taken()
        val scans = server.scanRows()

        val answer = phone.replays(sentReplay(1, "card" to OTHER_PEBBLIT)).taken()

        assertThat(answer["scans"].asInt()).isEqualTo(1)
        assertThat(answer["replays"].asInt()).isEqualTo(1)
        assertThat(phone.get("/me/scans")["replays"].asInt()).isEqualTo(1)
        assertThat(server.scanRows()).isEqualTo(scans)
        assertThat(server.replayRows().single())
            .containsEntry("scan_id", scanId(1))
            .containsEntry("app", "2.0 (31)")
            .containsEntry("data", "vision2-crop1/1200")
            .containsEntry("card_id", OTHER_PEBBLIT)
            .containsEntry("frames", null)
            .containsEntry("outcome", "WRONG")
    }

    @Test
    fun `there is one for each version of the scanner and its data`() {
        val phone = server.signedIn("mira")
        phone.scans(confirmed).taken()
        phone.replays(sentReplay(1)).taken()
        val saved = server.replayRows()

        server.clock.forward(Duration.ofHours(1))
        phone.replays(sentReplay(1)).taken()
        phone.replays(sentReplay(1, "card" to OTHER_PEBBLIT)).taken()

        assertThat(server.replayRows()).isEqualTo(saved)

        val answer = phone.replays(sentReplay(1, "data" to "vision2-crop1/1300"), sentReplay(1, "app" to "2.1")).taken()

        assertThat(answer["replays"].asInt()).isEqualTo(3)
    }

    @Test
    fun `needs the scan to be there, and to be one's own`() {
        server.signedIn("arne").scans(sentScan(2)).taken()
        val phone = server.signedIn("mira")
        phone.scans(confirmed).taken()

        val answer = phone.replays(sentReplay(2), sentReplay(1), sentReplay(3))

        assertThat(answer.refusedScans())
            .containsExactlyInAnyOrder(scanId(2) to "unknown_scan", scanId(3) to "unknown_scan")
        assertThat(server.replayRows().map { it["scan_id"] }).containsExactly(scanId(1))
    }

    @Test
    fun `bad ones are refused by themselves`() {
        val phone = server.signedIn("mira")
        phone.scans(confirmed).taken()

        val answer =
            phone.replays(
                sentReplay(1, "picture" to "x"),
                sentReplay(1, "card" to "en/moss9-999"),
                sentReplay(1),
                wrong = true,
            )

        assertThat(answer.refusedScans())
            .containsExactlyInAnyOrder(scanId(1) to "invalid", scanId(1) to "unknown_card")
        assertThat(answer["replays"].asInt()).isEqualTo(1)
    }

    @Test
    fun `is judged again when more is known about the scan`() {
        val phone = server.signedIn("mira")
        phone.scans(sentScan(1)).taken()
        phone.replays(sentReplay(1, "card" to OTHER_PEBBLIT)).taken()
        assertThat(server.replayRows().single()).containsEntry("outcome", "UNKNOWN")

        phone.scans(sentScan(1, "revision" to 2, "truth" to "corrected", "rightCard" to OTHER_PEBBLIT)).taken()

        assertThat(server.scanRows().single()).containsEntry("outcome", "WRONG")
        assertThat(server.replayRows().single()).containsEntry("outcome", "RIGHT")

        phone.scans(sentScan(1, "revision" to 3)).taken()

        assertThat(server.replayRows().single()).containsEntry("outcome", "UNKNOWN")
    }
}
