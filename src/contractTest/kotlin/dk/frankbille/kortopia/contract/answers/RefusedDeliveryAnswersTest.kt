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

/** When nothing of a delivery is saved. Each test has cards of its own. */
class RefusedDeliveryAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun cards(
        name: String,
        count: Int,
    ) =
        (1..count).map { mapOf("id" to "en/$name-$it", "set" to "en/moss1", "name" to "Mosskin", "number" to "$it") }

    private fun removals(lines: List<Map<String, String>>) =
        lines.map { mapOf("id" to it["id"], "removed" to true) }

    private fun bad(count: Int): List<Any> =
        List(count) { "not JSON" }

    @Nested
    inner class Strict {

        @Test
        fun `one refused line is enough, and nothing changes`() {
            val cursor = phone.get("/changes/cards").text("cursor")

            val answer = deliverer.deliver("/ingest/cards?strict=true", cards("strict", 20) + bad(1))

            kept.compare("delivery/strict", answer)
            phone.get("/cards/en/strict-1").expect(404)
            assertThat(phone.get("/changes/cards?cursor=$cursor").json.get("cards").isEmpty).isTrue()
        }
    }

    @Nested
    inner class TooManyRefused {

        @Test
        fun `one of ten refused lines is still saved`() {
            val answer = deliverer.deliver("/ingest/cards", cards("tenth", 18) + bad(2))

            kept.compare("delivery/a-tenth-refused", answer)
            phone.get("/cards/en/tenth-1").expect(200)
        }

        @Test
        fun `more than that isn't`() {
            val answer = deliverer.deliver("/ingest/cards", cards("more", 17) + bad(3))

            kept.compare("delivery/too-many-refused", answer)
            phone.get("/cards/en/more-1").expect(404)
        }

        @Test
        fun `only the first hundred refused lines are listed`() {
            val answer = deliverer.deliver("/ingest/cards", bad(105)).expect(422)

            assertThat(answer.json.get("refusedCount").asInt()).isEqualTo(105)
            val lines = answer.json.get("refused").toList().map { it.get("line").asInt() }
            assertThat(lines).containsExactlyElementsOf(1..100)
        }

        @Test
        fun `the first hundred are those with the lowest numbers, also in a long delivery`() {
            val lines = cards("long", 1500) + bad(60) + cards("longer", 1500) + bad(60)

            val answer = deliverer.deliver("/ingest/cards", lines).expect(200)

            val refused = answer.json.get("refused").toList().map { it.get("line").asInt() }
            assertThat(answer.json.get("refusedCount").asInt()).isEqualTo(120)
            assertThat(refused).containsExactlyElementsOf((1501..1560) + (3061..3100))
        }
    }

    @Nested
    inner class TooManyRemovals {

        @Test
        fun `more than a hundred removals aren't saved`() {
            val lines = cards("remove", 101)
            deliverer.deliver("/ingest/cards", lines).expect(200)

            val answer = deliverer.deliver("/ingest/cards", removals(lines))

            kept.compare("delivery/too-many-removals", answer)
            phone.get("/cards/en/remove-1").expect(200)
        }

        @Test
        fun `a hundred are`() {
            val lines = cards("hundred", 100)
            deliverer.deliver("/ingest/cards", lines).expect(200)

            deliverer.deliver("/ingest/cards", removals(lines)).expect(200)
        }

        @Test
        fun `more can be allowed`() {
            val lines = cards("allowed", 101)
            deliverer.deliver("/ingest/cards", lines).expect(200)

            val answer = deliverer.deliver("/ingest/cards?allowRemovals=101", removals(lines))

            kept.compare("delivery/removals-allowed", answer)
        }

        @Test
        fun `fewer can be allowed`() {
            val answer = deliverer.deliver(
                "/ingest/sets?allowRemovals=0",
                listOf(mapOf("id" to "en/fern1", "removed" to true)),
            )

            kept.compare("delivery/no-removals-allowed", answer)
        }
    }
}
