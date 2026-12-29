package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What the app gets about sets and cards. The tests only read, so they can come in any order. */
class CardAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        val deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Changes {

        @Test
        fun `everything comes the first time`() {
            kept.compare("cards/changes-first-time", phone.get("/changes/cards"))
        }

        @Test
        fun `nothing comes when nothing is new`() {
            val cursor = phone.get("/changes/cards").text("cursor")

            kept.compare("cards/changes-nothing-new", phone.get("/changes/cards?cursor=$cursor"))
        }

        @Test
        fun `a cursor for other languages is refused`() {
            val cursor = phone.get("/changes/cards?language=en").text("cursor")

            kept.compare("cards/changes-cursor-expired", phone.get("/changes/cards?cursor=$cursor"))
        }
    }

    @Nested
    inner class Sets {

        @Test
        fun `all sets come, the newest first`() {
            kept.compare("cards/sets", phone.get("/sets"))
        }

        @Test
        fun `the same sets aren't sent again`() {
            val etag = phone.get("/sets").header("ETag")!!

            val again = phone.get("/sets", "If-None-Match" to etag)

            kept.compare("cards/sets-not-changed", again)
            assertThat(again.header("ETag")).isEqualTo(etag)
        }
    }

    @Nested
    inner class OneCard {

        @Test
        fun `it has everything that is known about it`() {
            kept.compare("cards/card", phone.get("/cards/en/moss1-001"))
        }

        @Test
        fun `its id can have odd characters`() {
            kept.compare("cards/card-odd-id", phone.get("/cards/${MossHollow.ODD_ONE_IN_AN_ADDRESS}"))
        }

        @Test
        fun `one that doesn't exist isn't found`() {
            kept.compare("cards/card-not-found", phone.get("/cards/en/moss1-999"))
        }
    }
}
