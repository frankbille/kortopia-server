package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.MOSSKIT
import dk.frankbille.kortopia.server.fixture.OTHER_PEBBLIT
import dk.frankbille.kortopia.server.fixture.PEBBLIT
import dk.frankbille.kortopia.server.fixture.asked
import dk.frankbille.kortopia.server.fixture.base64
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.considered
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.fingerprints
import dk.frankbille.kortopia.server.fixture.gaveUp
import dk.frankbille.kortopia.server.fixture.pictureChecksum
import dk.frankbille.kortopia.server.fixture.pictureFingerprint
import dk.frankbille.kortopia.server.fixture.refusedScans
import dk.frankbille.kortopia.server.fixture.scanId
import dk.frankbille.kortopia.server.fixture.scanRow
import dk.frankbille.kortopia.server.fixture.scans
import dk.frankbille.kortopia.server.fixture.sentScan
import dk.frankbille.kortopia.server.fixture.taken
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

private const val NUMBERS_OF_A_PART = 768

class ScanJudgementTest {

    private val server = Server.shared

    @BeforeEach
    fun reset() {
        server.reset()
        server.deliverScannedCards()
    }

    private fun send(vararg scans: Map<String, Any?>) = server.signedIn("mira").scans(*scans).taken()

    private fun findColumn(
        column: String,
        count: Int,
    ) = (1..count).map { server.scanRow(it)[column] }

    @Test
    fun `says how each scan went, and never that it was right when nobody said so`() {
        send(
            sentScan(1, "truth" to "confirmed", "rightCard" to PEBBLIT),
            sentScan(2, "truth" to "corrected", "rightCard" to PEBBLIT),
            sentScan(3, "truth" to "corrected", "rightCard" to MOSSKIT),
            sentScan(4, "truth" to "confirmed", "rightCard" to OTHER_PEBBLIT),
            sentScan(5, "truth" to "wrong"),
            sentScan(6),
            sentScan(7, *asked(PEBBLIT, OTHER_PEBBLIT), "truth" to "confirmed", "rightCard" to PEBBLIT),
            sentScan(8, *gaveUp()),
            sentScan(9, *gaveUp(), "truth" to "corrected", "rightCard" to PEBBLIT),
        )

        assertThat(findColumn("outcome", 9))
            .containsExactly("RIGHT", "RIGHT", "WRONG", "WRONG", "WRONG", "UNKNOWN", "ASKED", "GAVE_UP", "GAVE_UP")
    }

    @Test
    fun `the same name and printed number is the same picture`() {
        server.sync().cards(card("en/moss1-004", more = arrayOf("printed" to "001/050")))

        send(sentScan(1, "truth" to "corrected", "rightCard" to "en/moss1-004"))

        assertThat(server.scanRow())
            .containsEntry("outcome", "SAME_PICTURE")
            .containsEntry("same_picture", true)
            .containsEntry("mixed_card_id", PEBBLIT)
    }

    /** Two cards whose artwork is this alike. */
    private class Pairing(
        val cosine: Double,
        val expected: String,
        val first: Array<Pair<String, Any?>> = arrayOf(),
        val second: Array<Pair<String, Any?>> = arrayOf(),
    )

    /** A half of a fingerprint of length 1, on two of its axes. */
    private fun part(
        axis: Int,
        cosine: Double,
    ): ByteArray {
        val buffer = ByteBuffer.allocate(NUMBERS_OF_A_PART * Short.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putShort(0, java.lang.Float.floatToFloat16(cosine.toFloat()))
        buffer.putShort(axis * Short.SIZE_BYTES, java.lang.Float.floatToFloat16(sqrt(1 - cosine * cosine).toFloat()))
        return buffer.array()
    }

    /** The whole card is the same for all, and doesn't count. */
    private fun line(
        card: String,
        vararg cosines: Double,
    ) = mapOf(
        "card" to card,
        "fingerprints" to
            cosines.mapIndexed { index, cosine ->
                pictureFingerprint(
                    pictureChecksum(index),
                    base64(part(axis = 1, cosine = cosine) + part(axis = 2, cosine = 0.0)),
                )
            },
    )

    @Test
    fun `alike artwork is the same picture, with the limits of the scanner`() {
        val other = arrayOf<Pair<String, Any?>>("name" to "Mosskit")
        val reprint = arrayOf<Pair<String, Any?>>("reprinted" to true)
        val byIna = arrayOf<Pair<String, Any?>>("illustrator" to "Ina Reed")
        val byBo = arrayOf<Pair<String, Any?>>("illustrator" to "Bo Fern")
        val pairings =
            listOf(
                Pairing(0.91, "SAME_PICTURE", second = other),
                Pairing(0.89, "WRONG", second = other),
                Pairing(0.81, "SAME_PICTURE"),
                Pairing(0.79, "WRONG"),
                Pairing(0.66, "SAME_PICTURE", first = reprint, second = reprint),
                Pairing(0.64, "WRONG", first = reprint, second = reprint),
                Pairing(0.79, "WRONG", first = reprint),
                Pairing(0.89, "WRONG", first = reprint, second = reprint + other),
                Pairing(0.89, "WRONG", first = byIna, second = byBo),
                Pairing(0.91, "SAME_PICTURE", first = byIna, second = byBo),
                Pairing(0.81, "SAME_PICTURE", first = byIna, second = byIna),
                Pairing(0.0, "WRONG"),
            )
        val ids = pairings.indices.map { "en/moss1-${100 + 2 * it}" to "en/moss1-${101 + 2 * it}" }
        val sync = server.sync()
        sync.cards(
            *pairings
                .zip(ids)
                .flatMap { (pairing, id) ->
                    listOf(card(id.first, more = pairing.first), card(id.second, more = pairing.second))
                }.toTypedArray(),
        )
        sync.fingerprints(
            *pairings
                .zip(ids)
                .flatMap { (pairing, id) -> listOf(line(id.first, 1.0), line(id.second, pairing.cosine)) }
                .toTypedArray(),
        )

        send(
            *ids
                .mapIndexed { index, id ->
                    sentScan(index + 1, "card" to id.first, "truth" to "corrected", "rightCard" to id.second)
                }.toTypedArray(),
        )

        assertThat(findColumn("outcome", pairings.size)).containsExactlyElementsOf(pairings.map { it.expected })
        assertThat(findColumn("same_picture", pairings.size))
            .containsExactlyElementsOf(pairings.map { it.expected == "SAME_PICTURE" })
    }

    @Test
    fun `any of the pictures of a card can be the alike one`() {
        val sync = server.sync()
        sync.fingerprints(line(PEBBLIT, 1.0), line(MOSSKIT, 0.0, 0.95))

        send(sentScan(1, "truth" to "corrected", "rightCard" to MOSSKIT))

        assertThat(server.scanRow()).containsEntry("outcome", "SAME_PICTURE")
    }

    @Test
    fun `says whether the number of the right card was read`() {
        server.sync().cards(card("en/moss1-005"))
        val right = arrayOf("truth" to "confirmed", "rightCard" to PEBBLIT)

        send(
            sentScan(1, *right),
            sentScan(2, *right, "numbers" to listOf("002/050", "001/050")),
            sentScan(3, *right, "numbers" to listOf("002/050")),
            sentScan(4, "numbers" to listOf("001/050")),
            sentScan(5, "truth" to "corrected", "rightCard" to "en/moss1-005", "numbers" to listOf("12/SV-P")),
        )

        assertThat(findColumn("number_reading", 5)).containsExactly("NONE", "RIGHT", "OTHER", "READ", "READ")
    }

    @Test
    fun `when it asked, the right card was mixed up with the most alike of the others`() {
        val truth = arrayOf("truth" to "corrected", "rightCard" to PEBBLIT)

        send(
            sentScan(
                1,
                *asked(PEBBLIT, OTHER_PEBBLIT, MOSSKIT),
                *truth,
                "considered" to considered(MOSSKIT to 0.9, OTHER_PEBBLIT to 0.8, PEBBLIT to 0.7),
            ),
            sentScan(2, *asked(PEBBLIT), *truth),
        )

        assertThat(server.scanRow(1))
            .containsEntry("outcome", "ASKED")
            .containsEntry("offered", "$PEBBLIT\n$OTHER_PEBBLIT\n$MOSSKIT")
            .containsEntry("mixed_card_id", MOSSKIT)
            .containsEntry("right_place", 3)
        assertThat(server.scanRow(2)).containsEntry("mixed_card_id", null).containsEntry("same_picture", false)
    }

    @Test
    fun `saves how alike the answer was, and how far ahead`() {
        val both = considered(PEBBLIT to 0.7, MOSSKIT to 0.9)

        send(
            sentScan(1, "considered" to both),
            sentScan(2, "card" to MOSSKIT, "considered" to both),
            sentScan(3, "considered" to considered(PEBBLIT to 1.005)),
            sentScan(4, *gaveUp(), "considered" to both),
            sentScan(5),
        )

        assertThat(findColumn("similarity", 5)).containsExactly(7000, 9000, 10000, 9000, null)
        assertThat(findColumn("margin", 5)).containsExactly(-2000, 2000, null, 2000, null)
    }

    @Test
    fun `a similarity that can't be one is refused`() {
        val answer =
            server.signedIn("mira").scans(
                sentScan(1, "considered" to considered(PEBBLIT to 1.02)),
                sentScan(2, "considered" to considered(PEBBLIT to -1.02)),
                wrong = true,
            )

        assertThat(answer.refusedScans()).containsExactly(scanId(1) to "invalid", scanId(2) to "invalid")
    }
}
