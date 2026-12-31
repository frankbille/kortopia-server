package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.TestClock
import dk.frankbille.kortopia.server.fixture.MOSSKIT
import dk.frankbille.kortopia.server.fixture.OTHER_PEBBLIT
import dk.frankbille.kortopia.server.fixture.PEBBLIT
import dk.frankbille.kortopia.server.fixture.asked
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.considered
import dk.frankbille.kortopia.server.fixture.countRows
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.refusedScans
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.scanId
import dk.frankbille.kortopia.server.fixture.scanRow
import dk.frankbille.kortopia.server.fixture.scanRows
import dk.frankbille.kortopia.server.fixture.scans
import dk.frankbille.kortopia.server.fixture.sentScan
import dk.frankbille.kortopia.server.fixture.taken
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.Executors

class ScanIntakeTest {

    private val server = Server.shared

    private val now = TestClock.START.toEpochMilli()

    @BeforeEach
    fun reset() {
        server.reset()
        server.deliverScannedCards()
    }

    private fun phone(username: String = "mira") = server.signedIn(username)

    @Nested
    inner class Saving {

        @Test
        fun `saves a scan with everything that was sent`() {
            val phone = phone()
            val scan =
                sentScan(
                    1,
                    "revision" to 4,
                    "at" to now - 1000,
                    "frames" to 7,
                    "considered" to considered(OTHER_PEBBLIT to 0.5, PEBBLIT to 0.8312),
                    "numbers" to listOf("001/050", "TG 12"),
                    "truth" to "corrected",
                    "rightCard" to OTHER_PEBBLIT,
                )

            val answer = phone.scans(scan).taken()

            assertThat(answer["scans"].asInt()).isEqualTo(1)
            assertThat(answer["replays"].asInt()).isZero()
            assertThat(server.scanRow())
                .containsEntry("id", scanId(1))
                .containsEntry("revision", 4)
                .containsEntry("scanned_at", now - 1000)
                .containsEntry("device", "iPhone18,1")
                .containsEntry("app", "1.4 (27)")
                .containsEntry("data", "vision2-crop1/1000")
                .containsEntry("system", "26.2")
                .containsEntry("answer", "CARD")
                .containsEntry("card_id", PEBBLIT)
                .containsEntry("rule", "number")
                .containsEntry("frames", 7)
                .containsEntry("offered", "")
                .containsEntry("considered", "$PEBBLIT 8312\n$OTHER_PEBBLIT 5000")
                .containsEntry("numbers", "001/050\nTG 12")
                .containsEntry("similarity", 8312)
                .containsEntry("margin", 3312)
                .containsEntry("truth", "CORRECTED")
                .containsEntry("right_card_id", OTHER_PEBBLIT)
                .containsEntry("about_card_id", OTHER_PEBBLIT)
                .containsEntry("outcome", "WRONG")
                .containsEntry("right_place", 2)
                .containsEntry("mixed_card_id", PEBBLIT)
                .containsEntry("same_picture", false)
                .containsEntry("number_reading", "OTHER")
            val mine = phone.get("/me/scans")
            assertThat(mine["scans"].asInt()).isEqualTo(1)
            assertThat(mine["replays"].asInt()).isZero()
            assertThat(mine["collection"].asInt()).isEqualTo(1)
            assertThat(mine["receiving"].asBoolean()).isTrue()
            assertThat(mine["keptDays"].asInt()).isEqualTo(365)
            assertThat(mine["mostScans"].asInt()).isEqualTo(10_000)
        }

        @Test
        fun `the same sent again changes nothing`() {
            val phone = phone()
            val scan = sentScan(1, "truth" to "confirmed", "rightCard" to PEBBLIT)
            phone.scans(scan).taken()
            val saved = server.scanRows()

            server.clock.forward(Duration.ofHours(1))
            val again = phone.scans(scan).taken()

            assertThat(again["scans"].asInt()).isEqualTo(1)
            assertThat(server.scanRows()).isEqualTo(saved)
        }

        @Test
        fun `a time in the future is saved as now`() {
            phone().scans(sentScan(1, "at" to now + 1_000_000)).taken()

            assertThat(server.scanRow()).containsEntry("scanned_at", now)
        }

        @Test
        fun `takes what it doesn't know the meaning of`() {
            phone()
                .scans(
                    sentScan(1, "rule" to "holoFoil2", "data" to "vision9-crop4/99999", "app" to "12.3.4 (999)"),
                    sentScan(2, "device" to "iPad16,3"),
                    sentScan(3, "device" to "arm64"),
                ).taken()

            assertThat(server.scanRow(1))
                .containsEntry("rule", "holoFoil2")
                .containsEntry("data", "vision9-crop4/99999")
                .containsEntry("app", "12.3.4 (999)")
            assertThat(server.countRows("scan")).isEqualTo(3)
        }

        @Test
        fun `a card that has since been removed is still taken`() {
            server.sync().cards(removed(MOSSKIT))

            phone().scans(sentScan(1, "card" to MOSSKIT, "truth" to "confirmed", "rightCard" to MOSSKIT)).taken()

            assertThat(server.scanRow()).containsEntry("outcome", "RIGHT")
        }

        @Test
        fun `two phones of a user both count, and two users with the same id don't touch each other`() {
            phone().scans(sentScan(1)).taken()
            val second = phone().scans(sentScan(2)).taken()
            val other = phone("arne").scans(sentScan(1, "truth" to "wrong", "revision" to 2)).taken()

            assertThat(second["scans"].asInt()).isEqualTo(2)
            assertThat(other["scans"].asInt()).isEqualTo(1)
            assertThat(phone().get("/me/scans")["scans"].asInt()).isEqualTo(2)
            assertThat(server.scanRows().map { it["truth"] }).containsExactlyInAnyOrder("UNKNOWN", "UNKNOWN", "WRONG")
        }

        @Test
        fun `the same scans sent at once are saved once`() {
            val phone = phone()
            val scans = (1..50).map { sentScan(it) }.toTypedArray()

            val threads = Executors.newFixedThreadPool(4)
            val answers =
                try {
                    (1..4).map { threads.submit<Int> { phone.scans(*scans).status } }.map { it.get() }
                } finally {
                    threads.shutdown()
                }

            assertThat(answers).containsOnly(200)
            assertThat(server.countRows("scan")).isEqualTo(50)
        }
    }

    @Nested
    inner class WhatIsSaidLater {

        private val answered = arrayOf("considered" to considered(PEBBLIT to 0.9, OTHER_PEBBLIT to 0.8))

        private val first = sentScan(1, *answered)
        private val corrected =
            sentScan(1, *answered, "revision" to 2, "truth" to "corrected", "rightCard" to OTHER_PEBBLIT)
        private val takenBack = sentScan(1, *answered, "revision" to 3)

        @Test
        fun `a truth that comes later is learned, and can be taken back`() {
            val phone = phone()
            phone.scans(first).taken()

            phone.scans(corrected).taken()

            assertThat(server.scanRow())
                .containsEntry("revision", 2)
                .containsEntry("truth", "CORRECTED")
                .containsEntry("outcome", "WRONG")
                .containsEntry("right_card_id", OTHER_PEBBLIT)
                .containsEntry("about_card_id", OTHER_PEBBLIT)
                .containsEntry("mixed_card_id", PEBBLIT)
                .containsEntry("right_place", 2)

            phone.scans(takenBack).taken()

            assertThat(server.scanRow())
                .containsEntry("revision", 3)
                .containsEntry("truth", "UNKNOWN")
                .containsEntry("outcome", "UNKNOWN")
                .containsEntry("right_card_id", null)
                .containsEntry("about_card_id", PEBBLIT)
                .containsEntry("mixed_card_id", null)
                .containsEntry("right_place", null)
        }

        @Test
        fun `an old message, and an equal one with other content, change nothing`() {
            val phone = phone()
            phone.scans(first).taken()
            phone.scans(takenBack).taken()
            val saved = server.scanRows()

            phone.scans(corrected).taken()
            phone.scans(first).taken()
            phone.scans(sentScan(1, "revision" to 3, "truth" to "confirmed", "rightCard" to PEBBLIT)).taken()

            assertThat(server.scanRows()).isEqualTo(saved)
        }

        @Test
        fun `the later message can arrive first`() {
            val phone = phone()
            phone.scans(corrected).taken()
            val saved = server.scanRows()

            phone.scans(first).taken()

            assertThat(server.scanRows()).isEqualTo(saved)
            assertThat(server.scanRow()).containsEntry("outcome", "WRONG").containsEntry("revision", 2)
        }

        @Test
        fun `of one that is in a request twice, the highest revision counts`() {
            val answer = phone().scans(takenBack, corrected, first).taken()

            assertThat(answer["scans"].asInt()).isEqualTo(1)
            assertThat(server.scanRow()).containsEntry("revision", 3).containsEntry("truth", "UNKNOWN")
        }

        @Test
        fun `what the scanner answered is never changed`() {
            val phone = phone()
            phone.scans(first).taken()
            val saved = server.scanRow()

            phone
                .scans(
                    sentScan(
                        1,
                        *asked(MOSSKIT),
                        "revision" to 2,
                        "at" to now - 5000,
                        "app" to "9.9",
                        "system" to "27.0",
                        "device" to "iPad16,3",
                        "data" to "other/5",
                        "frames" to 3,
                        "considered" to considered(MOSSKIT to 0.1),
                        "numbers" to listOf("003/050"),
                        "truth" to "confirmed",
                        "rightCard" to PEBBLIT,
                    ),
                ).taken()

            val changed =
                listOf("revision", "truth", "right_card_id", "about_card_id", "outcome", "right_place")
            assertThat(server.scanRow() - changed.toSet()).isEqualTo(saved - changed.toSet())
            assertThat(server.scanRow()).containsEntry("outcome", "RIGHT").containsEntry("right_place", 1)
        }
    }

    @Nested
    inner class BadOnes {

        @Test
        fun `each is refused by itself, and the rest are saved`() {
            val missing = "en/moss9-999"
            val bad =
                listOf(
                    "invalid" to sentScan(10, "id" to null),
                    "invalid" to sentScan(11, "id" to "call me maybe"),
                    "invalid" to sentScan(12, "picture" to "a secret picture"),
                    "invalid" to sentScan(13, "note" to "a secret note"),
                    "invalid" to sentScan(15, "revision" to 0),
                    "invalid" to sentScan(16, "answer" to "a secret answer"),
                    "invalid" to sentScan(17, "truth" to "a secret truth"),
                    "invalid" to sentScan(18, *asked(PEBBLIT), "card" to PEBBLIT),
                    "invalid" to sentScan(19, "truth" to "confirmed"),
                    "invalid" to sentScan(20, "rightCard" to PEBBLIT),
                    "invalid" to sentScan(21, "numbers" to listOf("Milk 2 l")),
                    "invalid" to sentScan(22, "numbers" to listOf("call me")),
                    "unknown_card" to sentScan(23, "card" to missing),
                    "unknown_card" to sentScan(24, "truth" to "corrected", "rightCard" to missing),
                    "unknown_card" to sentScan(25, *asked(PEBBLIT, missing)),
                    "unknown_card" to sentScan(26, "considered" to considered(missing to 0.5)),
                    "invalid" to
                        sentScan(27, "considered" to considered(*Array(13) { "en/moss1-${100 + it}" to 0.5 })),
                    "invalid" to sentScan(28, "considered" to considered(PEBBLIT to 0.5, PEBBLIT to 0.4)),
                    "too_old" to sentScan(29, "at" to now - Duration.ofDays(366).toMillis()),
                    "invalid" to sentScan(30, "app" to "a secret app"),
                    "invalid" to sentScan(31, "system" to "26.2b"),
                    "invalid" to sentScan(32, "device" to "Mira's iPhone"),
                    "invalid" to sentScan(33, "data" to "a secret/1"),
                    "invalid" to sentScan(34, "rule" to "a secret rule"),
                )

            val answer =
                phone().scans(
                    sentScan(1),
                    *bad.map { it.second }.toTypedArray(),
                    "a secret text",
                    sentScan(2),
                    wrong = true,
                )

            val expected =
                bad.map { (code, scan) ->
                    (scan["id"] as String?).orEmpty().takeIf { it.startsWith("0000") }.orEmpty() to code
                } + ("" to "invalid")
            assertThat(answer.refusedScans()).containsExactlyInAnyOrderElementsOf(expected)
            assertThat(answer["scans"].asInt()).isEqualTo(2)
            assertThat(server.scanRows().map { it["id"] }).containsExactly(scanId(1), scanId(2))
            for (refused in answer["refused"].values()) {
                assertThat(refused.get("detail").asString())
                    .doesNotContain("secret", "Milk", "call me", "moss9", "Mira", "26.2b")
            }
        }

        @Test
        fun `a null in the list is refused by itself too`() {
            val answer = phone().scans(sentScan(1), null, wrong = true)

            assertThat(answer.refusedScans()).containsExactly("" to "invalid")
            assertThat(server.countRows("scan")).isEqualTo(1)
        }

        @Test
        fun `text where there should be a number is refused`() {
            val text = listOf(mapOf("card" to PEBBLIT, "similarity" to "nearly"))

            val answer = phone().scans(sentScan(1, "considered" to text), wrong = true)

            assertThat(answer.refusedScans()).containsExactly(scanId(1) to "invalid")
        }

        @Test
        fun `more than 100 in a request saves nothing`() {
            val phone = phone()

            assertThat(phone.scans(*(1..101).map { sentScan(it) }.toTypedArray(), wrong = true).status)
                .isEqualTo(400)
            assertThat(server.countRows("scan")).isZero()

            phone.scans(*(1..100).map { sentScan(it) }.toTypedArray()).taken()
            assertThat(server.countRows("scan")).isEqualTo(100)
        }

        @Test
        fun `a wrong field in the request itself saves nothing`() {
            val body = mapOf("collection" to 1, "scans" to listOf(sentScan(1)), "picture" to "x")

            assertThat(phone().post("/me/scans", body, wrong = true).status).isEqualTo(400)
            assertThat(server.countRows("scan")).isZero()
        }
    }
}
