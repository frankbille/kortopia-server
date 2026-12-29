package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Contract
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.counts
import dk.frankbille.kortopia.server.fixture.gzip
import dk.frankbille.kortopia.server.fixture.ids
import dk.frankbille.kortopia.server.fixture.refusals
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.saved
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class CardDeliveryTest {

    private val server = Server.shared

    private lateinit var sync: Client

    private lateinit var user: Client

    @BeforeEach
    fun setUp() {
        server.reset()
        sync = server.sync()
        user = server.signedIn("reader")
    }

    private fun fetchCursor() = user.get("/changes/cards").expectOk()["cursor"].asString()

    private fun Answer.expectOk() = also { assertThat(status).describedAs(text).isEqualTo(200) }

    private fun fetchChangesSince(cursor: String) = user.get("/changes/cards?cursor=$cursor").expectOk().json

    private val fullSet =
        set(
            "en/mh",
            "series" to "Moss",
            "code" to "MH",
            "releaseDate" to "2029-04-01",
            "official" to 12,
            "names" to mapOf("ja" to "koke", "da" to "Moshul"),
        )

    private val fullCard =
        card(
            "en/mh-001",
            "en/mh",
            "printed" to "1/12",
            "position" to 1,
            "versions" to listOf("normal", "reverse"),
            "illustrator" to "A. Nobody",
            "rarity" to "Common",
            "category" to "Creature",
            "reprinted" to true,
            "references" to listOf(mapOf("source" to "elsewhere", "id" to "77", "version" to "reverse")),
            "extra" to
                mapOf("hp" to 40, "types" to listOf("Stone"), "attack" to mapOf("name" to "Roll", "damage" to 1.50)),
        )

    @Test
    fun `everything that was delivered about a card is in the answer for the card, and details are not in the set`() {
        sync.sets(fullSet)
        sync.cards(fullCard)

        val answer = user.get("/cards/en/mh-001")
        assertThat(answer["illustrator"].asString()).isEqualTo("A. Nobody")
        assertThat(answer["references"][0]["id"].asString()).isEqualTo("77")
        assertThat(answer["extra"]["attack"]["name"].asString()).isEqualTo("Roll")

        val listed = user.get("/sets/en/mh")["cards"][0]
        assertThat(listed.has("extra")).isFalse()
        assertThat(listed.has("references")).isFalse()
        assertThat(listed.get("printed").asString()).isEqualTo("1/12")
    }

    @Nested
    inner class SendingAgain {

        @Test
        fun `the same delivery twice changes nothing, and no phone hears of the second`() {
            assertThat(sync.sets(fullSet).counts()).containsExactly(1, 0, 0, 0)
            assertThat(sync.cards(fullCard, card("en/mh-002", "en/mh")).counts()).containsExactly(2, 0, 0, 0)

            val cursor = fetchCursor()

            assertThat(sync.sets(fullSet).counts()).containsExactly(0, 0, 1, 0)
            assertThat(sync.cards(fullCard, card("en/mh-002", "en/mh")).counts()).containsExactly(0, 0, 2, 0)

            val changes = fetchChangesSince(cursor)
            assertThat(changes.get("cursor").asString()).isEqualTo(cursor)
            assertThat(changes.ids("cards")).isEmpty()
            assertThat(changes.ids("sets")).isEmpty()
        }

        @Test
        fun `the order of fields in names and extra doesn't count as a change`() {
            sync.sets(fullSet)
            sync.cards(fullCard)
            val turned =
                fullCard +
                    (
                        "extra" to
                            mapOf(
                                "attack" to mapOf("damage" to 1.50, "name" to "Roll"),
                                "types" to listOf("Stone"),
                                "hp" to 40,
                            )
                    )

            assertThat(sync.cards(turned).counts()).containsExactly(0, 0, 1, 0)
            assertThat(
                sync.sets(fullSet + ("names" to mapOf("da" to "Moshul", "ja" to "koke"))).counts(),
            ).containsExactly(0, 0, 1, 0)
        }

        @Test
        fun `a line has everything about the card, and what is left out is empty afterwards`() {
            sync.sets(fullSet)
            sync.cards(fullCard)

            assertThat(sync.cards(card("en/mh-001", "en/mh", "position" to 1)).counts()).containsExactly(0, 1, 0, 0)

            val saved = user.get("/cards/en/mh-001")
            assertThat(
                saved.json.propertyNames(),
            ).containsExactlyInAnyOrder("id", "set", "name", "number", "versions", "reprinted", "stamped", "images")
            assertThat(saved["versions"].size()).isZero()
            assertThat(saved["reprinted"].asBoolean()).isFalse()
        }
    }

    @Nested
    inner class Listing {

        @Test
        fun `what is listed can be sent back as it is`() {
            sync.sets(fullSet, set("ja/M1L"), set("en/gone"))
            sync.cards(fullCard, card("ja/M1L-001", "ja/M1L"), card("en/gone-1", "en/gone", "position" to 4))
            sync.cards(removed("en/gone-1"))
            sync.sets(removed("en/gone"))

            val sets = sync.get("/ingest/sets")
            val cards = sync.get("/ingest/cards")

            assertThat(sets.headers.firstValue("Content-Type").get()).startsWith("application/x-ndjson")

            sets.text
                .lines()
                .filter { it.isNotEmpty() }
                .forEach { Contract.checkLine("SetLine", it) }
            cards.text
                .lines()
                .filter { it.isNotEmpty() }
                .forEach { Contract.checkLine("CardLine", it) }

            assertThat(
                sets.lines.map { it.get("id").asString() },
            ).containsExactlyInAnyOrder("en/gone", "en/mh", "ja/M1L")
            assertThat(
                cards.lines
                    .single { it.get("id").asString() == "en/gone-1" }
                    .get("removed")
                    .asBoolean(),
            ).isTrue()
            assertThat(
                cards.lines
                    .single { it.get("id").asString() == "en/gone-1" }
                    .get("position")
                    .asInt(),
            ).isEqualTo(4)
            assertThat(
                sync
                    .sets(
                        *sets.text
                            .lines()
                            .filter { it.isNotEmpty() }
                            .toTypedArray(),
                    ).counts(),
            ).containsExactly(0, 0, 3, 0)
            assertThat(
                sync
                    .cards(
                        *cards.text
                            .lines()
                            .filter {
                                it.isNotEmpty()
                            }.toTypedArray(),
                    ).counts(),
            ).containsExactly(0, 0, 3, 0)
        }

        @Test
        fun `lists more lines than one page`() {
            sync.sets(set("en/mh"))
            val many = (1..5003).map { card("en/mh-$it", "en/mh") }

            assertThat(sync.cards(*many.toTypedArray()).counts()).containsExactly(5003, 0, 0, 0)

            assertThat(
                sync
                    .get("/ingest/cards")
                    .lines
                    .map { it.get("id").asString() }
                    .toSet(),
            ).hasSize(5003)
        }
    }

    @Nested
    inner class RefusedLines {

        @Test
        fun `one bad line is refused and the others are saved`() {
            sync.sets(set("en/mh"))
            val lines = (1..19).map { card("en/mh-$it", "en/mh") } + card("en/mh-20", "en/nowhere")

            val answer = sync.deliver("/ingest/cards", lines)

            assertThat(answer.status).isEqualTo(200)
            assertThat(answer["saved"].asBoolean()).isTrue()
            assertThat(answer.counts()).containsExactly(19, 0, 0, 0)
            assertThat(answer["refusedCount"].asInt()).isEqualTo(1)
            assertThat(answer["refused"][0]["id"].asString()).isEqualTo("en/mh-20")
            assertThat(answer.refusals()).containsExactly(20 to "unknown_set")
            assertThat(user.get("/sets/en/mh")["cards"].size()).isEqualTo(19)
        }

        @Test
        fun `refuses lines that don't follow the contract, with the number of the line`() {
            sync.sets(set("en/mh"))
            val good = (1..400).map { card("en/mh-$it", "en/mh") }

            fun badCard(vararg more: Pair<String, Any?>) = card("en/mh-900", "en/mh") + more
            val wrong: List<Any> =
                listOf(
                    "not json",
                    "[1]",
                    "null",
                    """{"id":"en/mh-900","removed":true} {}""",
                    """{"id":"en/mh-900","id":"en/mh-901","removed":true}""",
                    badCard("colour" to "green"),
                    badCard("id" to "en/mh 900"),
                    badCard("id" to "EN/mh-900"),
                    badCard("id" to "en/a/b"),
                    badCard("id" to "en/.."),
                    badCard("id" to "en/a;b"),
                    badCard("id" to "en/a\\b"),
                    badCard("name" to ""),
                    badCard("name" to 7),
                    badCard("number" to "n".repeat(31)),
                    badCard("position" to 1.5),
                    badCard("position" to "1"),
                    badCard("position" to -1),
                    badCard("versions" to listOf("v".repeat(101))),
                    badCard("versions" to listOf(null)),
                    badCard("reprinted" to "yes"),
                    badCard("references" to listOf(mapOf("source" to "x"))),
                    badCard("references" to listOf(mapOf("source" to "x", "id" to "1", "more" to 1))),
                    badCard("extra" to "text"),
                    badCard("extra" to mapOf("long" to "x".repeat(17_000))),
                    badCard("names" to mapOf("en" to 1)),
                    badCard(
                        "names" to
                            (1..31).associate {
                                "l$it" to "x"
                            },
                    ),
                    card("en/mh-900", "en/mh") - "number",
                    """{"id":"en/mh-900","set":"en/mh","name":"\ud800","number":"1"}""",
                )

            val answer = sync.deliver("/ingest/cards", good + "" + wrong)

            assertThat(answer.status).isEqualTo(200)
            assertThat(answer.counts()).containsExactly(400, 0, 0, 0)
            assertThat(answer["refusedCount"].asInt())
                .describedAs(answer.text)
                .isEqualTo(wrong.size)
            assertThat(answer.refusals()).containsExactlyElementsOf(wrong.indices.map { 402 + it to "invalid" })
            assertThat(answer.text).doesNotContain("Exception", "tools.jackson", "dk.frankbille")
        }

        @Test
        fun `refuses a second line about the same card, and a line that is too long`() {
            sync.sets(set("en/mh"))
            val lines =
                (1..30).map { card("en/mh-$it", "en/mh") } +
                    card("en/mh-1", "en/mh", "name" to "Other") +
                    """{"id":"en/mh-31","name":"${"x".repeat(300_000)}"}"""

            val answer = sync.deliver("/ingest/cards", lines)

            assertThat(answer.refusals()).containsExactly(31 to "duplicate", 32 to "too_long")
            assertThat(user.get("/cards/en/mh-1")["name"].asString()).isEqualTo("Pebblit")
        }

        @Test
        fun `saves nothing when more than one in ten lines is refused`() {
            sync.sets(set("en/mh"))
            val lines: List<Any> = (1..8).map { card("en/mh-$it", "en/mh") } + "x" + "y"

            val answer = sync.deliver("/ingest/cards", lines)

            assertThat(answer.status).isEqualTo(422)
            assertThat(answer["saved"].asBoolean()).isFalse()
            assertThat(answer["code"].asString()).isEqualTo("too_many_refused")
            assertThat(answer.counts()).containsExactly(8, 0, 0, 0)
            assertThat(answer["refusedCount"].asInt()).isEqualTo(2)
            assertThat(user.get("/sets/en/mh")["cards"].size()).isZero()
        }

        @Test
        fun `a delivery of one bad line saves nothing, and only the first hundred refused are listed`() {
            assertThat(sync.deliver("/ingest/sets", listOf("x")).status).isEqualTo(422)

            val answer = sync.deliver("/ingest/sets", List(2500) { "x" })

            assertThat(answer["refusedCount"].asInt()).isEqualTo(2500)
            assertThat(answer["refused"].size()).isEqualTo(100)
            assertThat(answer["refused"][99]["line"].asInt()).isEqualTo(100)
        }

        @Test
        fun `strict saves nothing if any line is refused`() {
            val lines: List<Any> = (1..20).map { set("en/s$it") } + "x"

            val answer = sync.deliver("/ingest/sets?strict=true", lines)

            assertThat(answer.status).isEqualTo(422)
            assertThat(answer["code"].asString()).isEqualTo("strict")
            assertThat(user.get("/sets")["sets"].size()).isZero()
        }
    }

    @Nested
    inner class TheBody {

        @Test
        fun `an empty delivery does nothing`() {
            val plain = sync.deliver("/ingest/cards", emptyList())
            val zipped =
                sync.send(
                    "POST",
                    "/ingest/cards",
                    gzip(""),
                    "application/x-ndjson",
                    "Content-Encoding" to "gzip",
                )

            for (answer in listOf(plain, zipped)) {
                assertThat(answer.saved().counts()).containsExactly(0, 0, 0, 0)
            }
        }

        @Test
        fun `takes compressed lines, and saves nothing of a broken or cut off file`() {
            val text = (1..3000).joinToString("\n") { Answer.mapper.writeValueAsString(set("en/s$it")) }
            val zipped = gzip(text)

            fun send(body: ByteArray) =
                sync.send(
                    "POST",
                    "/ingest/sets",
                    body,
                    "application/x-ndjson",
                    "Content-Encoding" to "gzip",
                )

            for (broken in listOf(
                zipped.copyOf(zipped.size - 4),
                zipped.copyOf(zipped.size / 2),
                text.toByteArray(),
                ByteArray(0),
            )) {
                val answer = send(broken)
                assertThat(answer.status).describedAs(answer.text).isEqualTo(400)
                assertThat(answer["code"].asString()).isEqualTo("invalid")
            }
            assertThat(user.get("/sets")["sets"].size()).isZero()
            assertThat(send(zipped).saved().counts()).containsExactly(3000, 0, 0, 0)
        }

        @Test
        fun `only takes lines that are sent as lines`() {
            val line = """{"id":"en/mh","name":"Moss Hollow"}""".toByteArray()

            assertThat(
                sync.send("POST", "/ingest/sets", line, "application/x-www-form-urlencoded").status,
            ).isEqualTo(400)
            assertThat(
                sync.send("POST", "/ingest/sets", line, "application/x-ndjson", "Content-Encoding" to "br").status,
            ).isEqualTo(400)
            assertThat(
                sync.send("POST", "/ingest/sets?allowRemovals=-1", line, "application/x-ndjson").status,
            ).isEqualTo(400)
        }
    }

    @Nested
    inner class Removing {

        @Test
        fun `removes only what a line says, and no more than allowed`() {
            sync.sets(set("en/mh"))
            sync.cards(*(1..150).map { card("en/mh-$it", "en/mh") }.toTypedArray())
            val removals = (1..101).map { removed("en/mh-$it") }

            val refused = sync.deliver("/ingest/cards", removals)

            assertThat(refused.status).isEqualTo(422)
            assertThat(refused["code"].asString()).isEqualTo("too_many_removals")
            assertThat(refused.counts()).containsExactly(0, 0, 0, 101)
            assertThat(user.get("/sets/en/mh")["cards"].size()).isEqualTo(150)
            assertThat(sync.deliver("/ingest/cards?allowRemovals=1", removals.take(2)).status).isEqualTo(422)
            assertThat(
                sync.cards(*removals.toTypedArray(), query = "?allowRemovals=101").counts(),
            ).containsExactly(0, 0, 0, 101)
            assertThat(user.get("/sets/en/mh")["cards"].size()).isEqualTo(49)
        }

        @Test
        fun `a removed card is gone, comes back when sent again, and removing nothing changes nothing`() {
            sync.sets(set("en/mh"))
            sync.cards(card("en/mh-1"))

            assertThat(sync.cards(removed("en/mh-1"), removed("en/never-1")).counts()).containsExactly(0, 0, 1, 1)
            assertThat(sync.cards(removed("en/mh-1")).counts()).containsExactly(0, 0, 1, 0)
            assertThat(user.get("/cards/en/mh-1").status).isEqualTo(404)

            assertThat(sync.cards(card("en/mh-1")).counts()).containsExactly(0, 1, 0, 0)
            assertThat(user.get("/cards/en/mh-1").status).isEqualTo(200)
        }

        @Test
        fun `a set with cards can't be removed, and comes back when sent again`() {
            sync.sets(set("en/mh"))
            sync.cards(card("en/mh-1"))

            val refused = sync.deliver("/ingest/sets", listOf(removed("en/mh")))
            assertThat(refused.status).isEqualTo(422)
            assertThat(refused.refusals()).containsExactly(1 to "set_has_cards")

            sync.cards(removed("en/mh-1"))
            assertThat(sync.sets(removed("en/mh")).counts()).containsExactly(0, 0, 0, 1)
            assertThat(user.get("/sets/en/mh").status).isEqualTo(404)
            assertThat(user.get("/sets")["sets"].size()).isZero()
            assertThat(
                sync.deliver("/ingest/cards", listOf(card("en/mh-1"))).refusals(),
            ).containsExactly(1 to "unknown_set")
            assertThat(sync.sets(set("en/mh")).counts()).containsExactly(0, 1, 0, 0)
        }
    }

    @Nested
    inner class SetsAndIds {

        @Test
        fun `a card needs a set in its own language`() {
            sync.sets(set("en/neo1"), set("ja/neo1"))

            val answer = sync.deliver("/ingest/cards", listOf(card("en/neo1-1", "ja/neo1")))

            assertThat(answer.refusals()).containsExactly(1 to "unknown_set")
        }

        @Test
        fun `ids with odd characters and ids that differ only in case stay apart`() {
            sync.sets(set("en/odd"), set("ja/M1L"), set("en/m1l"))
            sync.cards(
                card("en/odd-%3F", "en/odd", "name" to "Query"),
                card("en/odd-!", "en/odd", "name" to "Bang"),
                card("ja/M1L-001", "ja/M1L", "name" to "Big"),
                card("en/m1l-001", "en/m1l", "name" to "Small"),
            )

            assertThat(user.get("/cards/en/odd-%253F")["name"].asString()).isEqualTo("Query")
            assertThat(user.get("/cards/en/odd-!")["name"].asString()).isEqualTo("Bang")
            assertThat(user.get("/cards/en/odd-%21")["name"].asString()).isEqualTo("Bang")
            assertThat(user.get("/cards/ja/M1L-001")["name"].asString()).isEqualTo("Big")
            assertThat(user.get("/cards/en/m1l-001")["name"].asString()).isEqualTo("Small")
            assertThat(user.get("/cards/ja/m1l-001").status).isEqualTo(404)
            assertThat(user.get("/cards/en/odd-%3F").status).isEqualTo(404) // a question mark isn't "%3F"
        }
    }
}
