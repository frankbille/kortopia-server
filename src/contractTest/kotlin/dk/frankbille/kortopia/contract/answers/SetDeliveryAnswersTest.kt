package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** What the program that delivers is told about sets. Each test has sets of its own. */
class SetDeliveryAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        phone = server.administrator()
        val card = mapOf("id" to "en/held1-1", "set" to "en/held1", "name" to "Holder", "number" to "1")
        deliverer.deliver("/ingest/sets", listOf(set("en/held1"))).expect(200)
        deliverer.deliver("/ingest/cards", listOf(card)).expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun set(
        id: String,
        name: String = "Bracken",
    ): Map<String, Any?> =
        mapOf("id" to id, "name" to name)

    private fun removed(id: String): Map<String, Any> =
        mapOf("id" to id, "removed" to true)

    @Test
    fun `it says how many were added, changed, unchanged and removed`() {
        deliverer.deliver("/ingest/sets", listOf(set("en/count1"), set("en/count2"), set("en/count3"))).expect(200)

        val answer = deliverer.deliver(
            "/ingest/sets",
            listOf(
                set("en/count1"),
                set("en/count2", name = "Tall Bracken"),
                removed("en/count3"),
                set("en/count4"),
                removed("en/never1"),
            ),
        )

        kept.compare("delivery/sets-saved", answer)
    }

    @Test
    fun `the same delivery twice changes nothing, and no phone hears of it`() {
        val lines = listOf(set("en/twice1"), removed("en/held2"))
        deliverer.deliver("/ingest/sets", lines).expect(200)
        val cursor = phone.get("/changes/cards").text("cursor")

        val again = deliverer.deliver("/ingest/sets", lines)

        kept.compare("delivery/sets-same-again", again)
        assertThat(phone.get("/changes/cards?cursor=$cursor").text("cursor")).isEqualTo(cursor)
    }

    @Test
    fun `every way a line can be refused`() {
        val tooManyNames = (1..31).associate { "a$it" to "Name" }
        val bad: List<Any> = listOf(
            "not JSON",
            "[1]",
            """{"id":"en/bad1","name":"A","name":"B"}""",
            """{"id":"en/bad2","name":"A"} {}""",
            """{"name":"Without an id"}""",
            mapOf("id" to "bracken", "name" to "A"),
            set("en/bad3") + ("colour" to "green"),
            set("en/bad4") + ("somebody@example.org" to "green"),
            mapOf("id" to "en/bad5", "name" to 7),
            set("en/bad6") + ("official" to "7"),
            set("en/bad7") + ("official" to 1.5),
            set("en/bad8") + ("removed" to "yes"),
            set("en/bad9") + ("names" to listOf("A")),
            set("en/bad10") + ("language" to "ja"),
            mapOf("id" to "en/bad11"),
            set("en/bad12", name = ""),
            set("en/bad13", name = "x".repeat(201)),
            """{"id":"en/bad14","name":"half \ud800"}""",
            set("en/bad15") + ("series" to "x".repeat(201)),
            set("en/bad16") + ("code" to "x".repeat(21)),
            set("en/bad17") + ("releaseDate" to "2024-02-30"),
            set("en/bad18") + ("releaseDate" to ""),
            set("en/bad19") + ("official" to -1),
            set("en/bad20") + ("official" to 100_001),
            set("en/bad21") + ("names" to tooManyNames),
            set("en/bad22") + ("names" to mapOf("da" to null)),
            set("en/bad23") + ("names" to mapOf("da" to "x".repeat(201))),
            set("en/twin1"),
            set("en/twin1"),
            removed("en/held1"),
            "x".repeat(256 * 1024 + 1),
        )
        val good = (1..300).map { set("en/good$it") }

        val answer = deliverer.deliver("/ingest/sets", bad + good)

        kept.compare("delivery/sets-refused-lines", answer)
    }

    @Test
    fun `a set that is removed is added again as a change`() {
        deliverer.deliver("/ingest/sets", listOf(set("en/back1"))).expect(200)
        deliverer.deliver("/ingest/sets", listOf(removed("en/back1"))).expect(200)

        val answer = deliverer.deliver("/ingest/sets", listOf(set("en/back1"))).expect(200)

        assertThat(answer.json.get("changed").asInt()).isEqualTo(1)
        phone.get("/sets/en/back1").expect(200)
    }

    @Test
    fun `the sets of the pretend world are all taken`() {
        val answer = deliverer.deliver("/ingest/sets", MossHollow.sets)

        kept.compare("delivery/sets-first-time", answer)
    }
}
