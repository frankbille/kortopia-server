package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What counts as the same set or card, when it is written in another way. */
class SameAgainDeliveryAnswersTest {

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

    private fun backwards(line: Map<String, Any?>): Map<String, Any?> =
        line.entries.reversed().associate { (field, value) -> field to turned(value) }

    private fun turned(value: Any?): Any? =
        when (value) {
            is Map<*, *> -> value.entries.reversed().associate { it.key to turned(it.value) }
            else -> value
        }

    private fun assertUnchanged(
        path: String,
        line: Map<String, Any?>,
    ) {
        val answer = deliverer.deliver(path, listOf(line)).expect(200)

        assertThat(answer.json.get("unchanged").asInt()).describedAs(answer.toString()).isEqualTo(1)
    }

    @Nested
    inner class Unchanged {

        @Test
        fun `a set with its fields and names in the opposite order`() {
            assertUnchanged("/ingest/sets", backwards(MossHollow.set))
        }

        @Test
        fun `a card with its fields, names and extra in the opposite order`() {
            assertUnchanged("/ingest/cards", backwards(MossHollow.pebblit))
        }

        @Test
        fun `a set with nothing in the fields it can be without`() {
            val optional = listOf("language", "names", "series", "code", "releaseDate", "official", "removed")

            assertUnchanged("/ingest/sets", MossHollow.bareSet + optional.associateWith { null })
        }

        @Test
        fun `a set with empty texts and names`() {
            val empty = mapOf("series" to "", "code" to "", "names" to emptyMap<String, String>(), "removed" to false)

            assertUnchanged("/ingest/sets", MossHollow.bareSet + empty)
        }

        @Test
        fun `a card with nothing in the fields it can be without`() {
            val optional = listOf(
                "names", "printed", "position", "versions", "illustrator", "rarity", "category", "reprinted", "stamped",
                "references", "extra", "removed",
            )

            assertUnchanged("/ingest/cards", MossHollow.fernling + optional.associateWith { null })
        }

        @Test
        fun `a card with empty texts and lists`() {
            val empty = mapOf(
                "names" to emptyMap<String, String>(),
                "printed" to "",
                "position" to 0,
                "versions" to emptyList<String>(),
                "illustrator" to "",
                "rarity" to "",
                "category" to "",
                "reprinted" to false,
                "stamped" to false,
                "references" to emptyList<Any>(),
                "extra" to emptyMap<String, Any>(),
            )

            assertUnchanged("/ingest/cards", MossHollow.fernling + empty)
        }
    }

    @Nested
    inner class Changed {

        @Test
        fun `references in another order`() {
            val references = listOf(mapOf("source" to "a", "id" to "1"), mapOf("source" to "b", "id" to "2"))
            val card = MossHollow.fernling + ("id" to "en/moss1-010") + ("references" to references)
            deliverer.deliver("/ingest/cards", listOf(card)).expect(200)

            val answer = deliverer.deliver("/ingest/cards", listOf(card + ("references" to references.reversed())))

            kept.compare("delivery/references-in-another-order", answer)
        }
    }

    @Nested
    inner class NumbersInExtra {

        private val line = """{"id":"en/moss1-020","set":"en/moss1","name":"Countling","number":"20",""" +
            """"extra":{"whole":1.0,"power":1e3,"big":12345678901234567890,"tenth":0.1,"small":1.50E-7,""" +
            """"zero":-0.0,"long":0.1000000000000000000001}}"""

        private fun deliver(): Answer =
            deliverer.deliver("/ingest/cards", listOf(line)).expect(200)

        @Test
        fun `they are given out as the server keeps them`() {
            deliver()

            kept.compare("delivery/card-with-numbers", phone.get("/cards/en/moss1-020"))
        }

        @Test
        fun `the same numbers again change nothing`() {
            deliver()

            assertThat(deliver().json.get("unchanged").asInt()).isEqualTo(1)
        }
    }
}
