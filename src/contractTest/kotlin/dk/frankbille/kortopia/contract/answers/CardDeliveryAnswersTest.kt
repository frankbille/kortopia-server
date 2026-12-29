package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** What the program that delivers is told about cards. Each test has cards of its own. */
class CardDeliveryAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        deliverer.deliver("/ingest/sets", MossHollow.sets).expect(200)
        val gone = mapOf("id" to "en/gone1", "name" to "Gone")
        deliverer.deliver("/ingest/sets", listOf(gone)).expect(200)
        deliverer.deliver("/ingest/sets", listOf(removed("en/gone1"))).expect(200)
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun card(
        id: String,
        name: String = "Mosskin",
    ): Map<String, Any?> =
        mapOf("id" to id, "set" to "en/moss1", "name" to name, "number" to "7")

    private fun removed(id: String): Map<String, Any> =
        mapOf("id" to id, "removed" to true)

    private fun reference(
        source: String? = "market",
        id: String? = "1",
        version: String? = null,
    ) =
        mapOf("source" to source, "id" to id, "version" to version)

    @Test
    fun `it says how many were added, changed, unchanged and removed`() {
        val before = listOf(card("en/count-1"), card("en/count-2"), card("en/count-3"))
        deliverer.deliver("/ingest/cards", before).expect(200)

        val answer = deliverer.deliver(
            "/ingest/cards",
            listOf(
                card("en/count-1"),
                card("en/count-2", name = "Old Mosskin"),
                removed("en/count-3"),
                card("en/count-4"),
                removed("en/never-1"),
            ),
        )

        kept.compare("delivery/cards-saved", answer)
    }

    @Test
    fun `the same delivery twice changes nothing, and no phone hears of it`() {
        val lines = listOf(card("en/twice-1"), removed("en/never-2"))
        deliverer.deliver("/ingest/cards", lines).expect(200)
        val cursor = phone.get("/changes/cards").text("cursor")

        val again = deliverer.deliver("/ingest/cards", lines)

        kept.compare("delivery/cards-same-again", again)
        assertThat(phone.get("/changes/cards?cursor=$cursor").text("cursor")).isEqualTo(cursor)
    }

    @Test
    fun `every way a line can be refused`() {
        val bad: List<Any> = listOf(
            "not JSON",
            """{"set":"en/moss1","name":"Without an id","number":"1"}""",
            card("en/bad-1") + ("colour" to "green"),
            card("en/bad-2") + ("position" to 1.5),
            card("en/bad-3") + ("reprinted" to "yes"),
            card("en/bad-4") + ("versions" to "normal"),
            card("en/bad-5") + ("references" to listOf(reference() + ("colour" to "green"))),
            card("en/bad-6") + ("set" to "moss1"),
            card("en/bad-7") - "set",
            card("en/bad-8") - "name",
            card("en/bad-9") - "number",
            card("en/bad-10", name = ""),
            card("en/bad-11", name = "x".repeat(201)),
            card("en/bad-12") + ("number" to "x".repeat(31)),
            card("en/bad-13") + ("printed" to "x".repeat(41)),
            card("en/bad-14") + ("illustrator" to "x".repeat(201)),
            card("en/bad-15") + ("rarity" to "x".repeat(101)),
            card("en/bad-16") + ("category" to "x".repeat(101)),
            card("en/bad-17") + ("position" to -1),
            card("en/bad-18") + ("position" to 1_000_001),
            card("en/bad-19") + ("versions" to List(101) { "v$it" }),
            card("en/bad-20") + ("versions" to listOf(null)),
            card("en/bad-21") + ("versions" to listOf("x".repeat(101))),
            card("en/bad-22") + ("versions" to listOf("new\nline")),
            card("en/bad-23") + ("names" to mapOf("da" to null)),
            card("en/bad-24") + ("references" to List(201) { reference() }),
            card("en/bad-25") + ("references" to listOf(reference(source = null))),
            card("en/bad-26") + ("references" to listOf(reference(id = null))),
            card("en/bad-27") + ("references" to listOf(null)),
            card("en/bad-28") + ("references" to listOf(reference(source = "x".repeat(41)))),
            card("en/bad-29") + ("references" to listOf(reference(id = "x".repeat(101)))),
            card("en/bad-30") + ("references" to listOf(reference(version = "x".repeat(101)))),
            card("en/bad-31") + ("extra" to listOf("Moss")),
            card("en/bad-32") + ("extra" to mapOf("text" to "x".repeat(16 * 1024))),
            card("en/bad-33") + ("set" to "en/none1"),
            card("en/bad-34") + ("set" to "ja/koke1"),
            card("en/bad-35") + ("set" to "en/gone1"),
            card("en/twin-1"),
            card("en/twin-1"),
        )
        val good = (1..400).map { card("en/good-$it") }

        val answer = deliverer.deliver("/ingest/cards", bad + good)

        kept.compare("delivery/cards-refused-lines", answer)
    }

    @Test
    fun `a card can be removed with only its id`() {
        deliverer.deliver("/ingest/cards", listOf(card("en/short-1"))).expect(200)

        val answer = deliverer.deliver("/ingest/cards", listOf(removed("en/short-1"))).expect(200)

        assertThat(answer.json.get("removed").asInt()).isEqualTo(1)
        phone.get("/cards/en/short-1").expect(404)
    }
}
