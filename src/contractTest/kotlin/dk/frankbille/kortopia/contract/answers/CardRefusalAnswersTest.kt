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

/** What the app is told when it asks for changes or cards in a wrong way. */
class CardRefusalAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        MossHollow.deliverCards(server.newDeliverer())
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun cursor(): CursorContent =
        CursorContent.of(phone.get("/changes/cards").text("cursor"))

    @Nested
    inner class Limit {

        @Test
        fun `it can't be nothing`() {
            kept.compare("cards/changes-limit-zero", phone.get("/changes/cards?limit=0"))
        }

        @Test
        fun `it can't be more than ten thousand`() {
            kept.compare("cards/changes-limit-too-high", phone.get("/changes/cards?limit=10001"))
            phone.get("/changes/cards?limit=10000").expect(200)
        }

        @Test
        fun `it has to be a number`() {
            kept.compare("cards/changes-limit-not-a-number", phone.get("/changes/cards?limit=many"))
        }
    }

    @Nested
    inner class Language {

        @Test
        fun `changes aren't given for something that isn't a language`() {
            kept.compare("cards/changes-not-a-language", phone.get("/changes/cards?language=English"))
        }

        @Test
        fun `sets aren't given for something that isn't a language`() {
            kept.compare("cards/sets-not-a-language", phone.get("/sets?language=English"))
        }
    }

    @Nested
    inner class Cursor {

        @Test
        fun `a text that isn't a cursor is refused`() {
            kept.compare("cards/changes-not-a-cursor", phone.get("/changes/cards?cursor=nothing"))
        }

        @Test
        fun `a cursor with a key of another kind is refused`() {
            val wrong = cursor().copy(key = "x").written()

            kept.compare("cards/changes-cursor-wrong-key", phone.get("/changes/cards?cursor=$wrong"))
        }

        @Test
        fun `a cursor with an empty character in its key is refused`() {
            val wrong = cursor().copy(key = "1en/\u0000").written()

            assertThat(phone.get("/changes/cards?cursor=$wrong").expect(400).text("code")).isEqualTo("invalid")
        }

        @Test
        fun `a cursor from before the server was put back has expired`() {
            val old = cursor().copy(epoch = "00000000").written()

            assertThat(phone.get("/changes/cards?cursor=$old").expect(410).text("code")).isEqualTo("cursor_expired")
        }

        @Test
        fun `a cursor from after the newest change has expired`() {
            val ahead = cursor().copy(change = "4").written()
            val next = cursor().copy(change = "3").written()

            kept.compare("cards/changes-cursor-from-ahead", phone.get("/changes/cards?cursor=$ahead"))
            phone.get("/changes/cards?cursor=$next").expect(200)
        }
    }
}
