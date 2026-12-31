package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import dk.frankbille.kortopia.contract.world.Scans
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What came of scans, as a phone sends it, and what is said about them later. */
class ScanAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @BeforeAll
    fun deliverCards() {
        MossHollow.deliverCards(server.newDeliverer())
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class SendingScans {

        @Test
        fun `a user without scans`() {
            val phone = server.newUser("anna")

            kept.compare("scans/mine-none", phone.get("/me/scans"))
        }

        @Test
        fun `the first ones are taken, and the same again changes nothing`() {
            val phone = server.newUser("bo")
            val scans = Scans.scans(Scans.scan(1), Scans.asked(2))

            kept.compare("scans/sent", phone.post("/me/scans", scans))
            kept.compare("scans/sent-again", phone.post("/me/scans", scans))
            kept.compare("scans/mine", phone.get("/me/scans"))
        }

        @Test
        fun `what is said later is taken, and what the scanner answered stays`() {
            val phone = server.newUser("cleo")
            phone.post("/me/scans", Scans.scans(Scans.scan(1))).expect(200)
            val later = Scans.scan(1) +
                mapOf("revision" to 2, "card" to Scans.FERNLING, "truth" to "corrected", "rightCard" to Scans.FERNLING)

            val answer = phone.post("/me/scans", Scans.scans(later))

            kept.compare("scans/corrected", answer)
            val saved = server.database.rows(
                "SELECT card_id, right_card_id, revision FROM scan WHERE user_id = ?",
                phone.get("/me").text("id"),
            ).single()
            assertThat(saved.values).containsExactly(Scans.PEBBLIT, Scans.FERNLING, 2)
        }

        @Test
        fun `bad ones are refused and the good ones beside them are saved`() {
            val phone = server.newUser("dina")

            val answer = phone.post(
                "/me/scans",
                Scans.scans(
                    Scans.scan(1),
                    Scans.scan(2) + ("truth" to "sure"),
                    Scans.scan(3) + ("photo" to "not a field"),
                    Scans.scan(4) + ("card" to "en/moss1-099"),
                    Scans.scan(5, at = LONG_AGO),
                    "not an object",
                    Scans.scan(6),
                ),
            )

            kept.compare("scans/some-refused", answer)
        }

        @Test
        fun `more than 100 at once are too many`() {
            val phone = server.newUser("ebbe")
            val scans = List(101) { Scans.scan(it + 1) }

            val answer = phone.post("/me/scans", Scans.scans(*scans.toTypedArray()))

            kept.compare("scans/too-many-at-once", answer)
        }

        @Test
        fun `a request without the collection is refused`() {
            val phone = server.newUser("frida")

            kept.compare("scans/without-collection", phone.post("/me/scans", mapOf("scans" to emptyList<Any>())))
        }

        @Test
        fun `a body of more than 256 KB is too large`() {
            val phone = server.newUser("gorm")

            val answer = phone.post("/me/scans", tooLarge("scans"))

            // Refused by its length alone, before the server adds the headers that every other answer has.
            kept.compare("scans/too-large", answer, hasSecurityHeaders = false)
        }
    }

    @Nested
    inner class SendingReplays {

        @Test
        fun `they are taken, and the same again changes nothing`() {
            val phone = newPhoneWithScan("hans")
            val replays = Scans.replays(Scans.replay(1))

            kept.compare("scans/replays-sent", phone.post("/me/scans/replays", replays))
            kept.compare("scans/replays-sent-again", phone.post("/me/scans/replays", replays))
        }

        @Test
        fun `bad ones, and those of scans the server doesn't have, are refused`() {
            val phone = newPhoneWithScan("ida")

            val answer = phone.post(
                "/me/scans/replays",
                Scans.replays(
                    Scans.replay(1),
                    Scans.replay(2),
                    Scans.replay(1) + ("answer" to "perhaps"),
                    Scans.replay(1) + mapOf("answer" to "card", "card" to "en/moss1-099", "rule" to "number"),
                ),
            )

            kept.compare("scans/replays-some-refused", answer)
        }

        @Test
        fun `a request without the collection is refused`() {
            val phone = server.newUser("jens")
            val body = mapOf("replays" to emptyList<Any>())

            kept.compare("scans/replays-without-collection", phone.post("/me/scans/replays", body))
        }

        @Test
        fun `a body of more than 256 KB is too large`() {
            val phone = server.newUser("kaj")

            val answer = phone.post("/me/scans/replays", tooLarge("replays"))

            kept.compare("scans/replays-too-large", answer, hasSecurityHeaders = false)
        }
    }

    @Nested
    inner class Deleting {

        @Test
        fun `all of them go, and what is still on its way is refused`() {
            val phone = newPhoneWithScan("lise")
            phone.post("/me/scans/replays", Scans.replays(Scans.replay(1))).expect(200)
            val other = newPhoneWithScan("mads")

            kept.compare("scans/deleted", phone.delete("/me/scans"))
            kept.compare("scans/sent-after-deleted", phone.post("/me/scans", Scans.scans(Scans.scan(2))))
            val late = phone.post("/me/scans/replays", Scans.replays(Scans.replay(1)))
            kept.compare("scans/replays-after-deleted", late)

            phone.get("/me/scans").expect(200).also { assertThat(it.json.get("scans").asInt()).isZero() }
            assertThat(other.get("/me/scans").json.get("scans").asInt()).isEqualTo(1)
        }
    }

    @Nested
    inner class TurnedOff {

        @Test
        fun `nothing is taken, and what is there can be seen and deleted`() {
            TestServer(settings = mapOf("KORTOPIA_SCAN_RESULTS" to "false")).use { off ->
                val phone = off.newUser("nina")

                kept.compare("scans/off", phone.post("/me/scans", Scans.scans(Scans.scan(1))))
                kept.compare("scans/replays-off", phone.post("/me/scans/replays", Scans.replays(Scans.replay(1))))
                kept.compare("scans/mine-off", phone.get("/me/scans"))
                phone.delete("/me/scans").expect(200)
            }
        }
    }

    private fun newPhoneWithScan(username: String): Client {
        val phone = server.newUser(username)
        phone.post("/me/scans", Scans.scans(Scans.scan(1))).expect(200)
        return phone
    }

    private fun tooLarge(list: String): String =
        """{"collection": 1, "$list": []${" ".repeat(256 * 1024)}}"""

    private companion object {

        /** In June 2024, which is longer ago than scans are kept. */
        const val LONG_AGO = 1_718_000_000_000L
    }
}
