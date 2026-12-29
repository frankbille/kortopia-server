package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** The sets and cards that the program that delivers gets back. Nothing changes after the start. */
class ListedDeliveryAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        deliverer.deliver("/ingest/cards", listOf(mapOf("id" to "ja/koke1-001", "removed" to true))).expect(200)
        deliverer.deliver("/ingest/sets", listOf(mapOf("id" to "ja/koke1", "removed" to true))).expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `all sets come as lines, also removed ones`() {
        kept.compare("delivery/listed-sets", deliverer.get("/ingest/sets"))
    }

    @Test
    fun `all cards come as lines, also removed ones`() {
        kept.compare("delivery/listed-cards", deliverer.get("/ingest/cards"))
    }

    @Test
    fun `the listed sets can be delivered again without changing anything`() {
        assertThatNothingChanges("/ingest/sets", count = 3)
    }

    @Test
    fun `the listed cards can be delivered again without changing anything`() {
        assertThatNothingChanges("/ingest/cards", count = 4)
    }

    private fun assertThatNothingChanges(
        path: String,
        count: Int,
    ) {
        val lines = deliverer.get(path).text.lines().filter { it.isNotBlank() }

        val answer = deliverer.deliver(path, lines).expect(200)

        assertThat(answer.json.get("unchanged").asInt()).describedAs(answer.toString()).isEqualTo(count)
    }
}
