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

/** The list of sets, and one set with its cards. The tests only read. */
class SetAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        val deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        deliverer.deliver("/ingest/sets", listOf(mapOf("id" to "en/reed1", "name" to "Reed Marsh"))).expect(200)
        deliverer.deliver(
            "/ingest/cards",
            listOf(
                reed("en/reed1-c", position = 2),
                reed("en/reed1-b", position = 1),
                reed("en/reed1-d", position = 0),
                reed("en/reed1-a", position = 2),
            ),
        ).expect(200)
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun reed(
        id: String,
        position: Int,
    ) =
        mapOf("id" to id, "set" to "en/reed1", "name" to "Reedling", "number" to "1", "position" to position)

    @Nested
    inner class AllSets {

        @Test
        fun `all sets come, the newest first`() {
            kept.compare("cards/sets", phone.get("/sets"))
        }

        @Test
        fun `the sets of one language can be asked for`() {
            kept.compare("cards/sets-one-language", phone.get("/sets?language=ja"))
        }

        @Test
        fun `a language without sets gives an empty list`() {
            kept.compare("cards/sets-none", phone.get("/sets?language=da"))
        }

        @Test
        fun `the same sets aren't sent again`() {
            val etag = phone.get("/sets").header("ETag")!!

            val again = phone.get("/sets", "If-None-Match" to etag)

            kept.compare("cards/sets-not-changed", again)
            assertThat(again.header("ETag")).isEqualTo(etag)
        }

        @Test
        fun `each choice of languages has an ETag of its own`() {
            val all = phone.get("/sets").header("ETag")
            val english = phone.get("/sets?language=en").header("ETag")

            assertThat(english).isNotEqualTo(all)
        }
    }

    @Nested
    inner class OneSet {

        @Test
        fun `it comes with all its cards`() {
            kept.compare("cards/set", phone.get("/sets/en/moss1"))
        }

        @Test
        fun `cards are in the order of their position, and then of their id`() {
            val cards = phone.get("/sets/en/reed1").json.get("cards").toList().map { it.get("id").asString() }

            assertThat(cards).containsExactly("en/reed1-d", "en/reed1-b", "en/reed1-a", "en/reed1-c")
        }

        @Test
        fun `a set without cards has an empty list`() {
            kept.compare("cards/set-without-cards", phone.get("/sets/en/fern1"))
        }

        @Test
        fun `the same set isn't sent again`() {
            val etag = phone.get("/sets/en/moss1").header("ETag")!!

            val again = phone.get("/sets/en/moss1", "If-None-Match" to etag)

            kept.compare("cards/set-not-changed", again)
            assertThat(again.header("ETag")).isEqualTo(etag)
        }

        @Test
        fun `one that doesn't exist isn't found`() {
            kept.compare("cards/set-not-found", phone.get("/sets/en/moss9"))
        }
    }

    @Nested
    inner class IfNoneMatch {

        private fun statusFor(ifNoneMatch: (String) -> String): Int {
            val etag = phone.get("/sets").header("ETag")!!
            return phone.get("/sets", "If-None-Match" to ifNoneMatch(etag)).status
        }

        @Test
        fun `it can have a list of ETags`() {
            assertThat(statusFor { "\"one\", $it, \"two\"" }).isEqualTo(304)
        }

        @Test
        fun `a star is every ETag`() {
            assertThat(statusFor { "*" }).isEqualTo(304)
        }

        @Test
        fun `an ETag counts without its W`() {
            assertThat(statusFor { it.removePrefix("W/") }).isEqualTo(304)
        }

        @Test
        fun `another ETag gets the sets`() {
            assertThat(statusFor { "\"one\"" }).isEqualTo(200)
        }
    }
}
