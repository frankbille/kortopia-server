package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What the program that delivers is told about pictures. Each test has cards of its own. */
class ImageDeliveryAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    private val tiny = Drawings.png(1, width = 16, height = 16)

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        deliverer.deliver("/ingest/cards", listOf(mapOf("id" to "ja/koke1-001", "removed" to true))).expect(200)
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    /** New cards, and their ids. */
    private fun newCards(
        name: String,
        count: Int,
    ): List<String> {
        val ids = (1..count).map { "en/$name-$it" }
        val lines = ids.map { mapOf("id" to it, "set" to "en/moss1", "name" to "Mosskin", "number" to "1") }
        deliverer.deliver("/ingest/cards", lines).expect(200)
        return ids
    }

    private fun deliver(
        vararg files: Pair<String, ByteArray>,
    ): Answer =
        deliverer.deliverPictures(files.toList())

    private fun cursor(): String =
        phone.get("/changes/cards").text("cursor")

    @Nested
    inner class Saved {

        @Test
        fun `pictures of all three kinds are saved`() {
            val (first, second) = newCards("kinds", 2)

            val answer = deliver(
                "large:$first" to Drawings.png(120),
                "small:$first" to Drawings.jpeg(120),
                "large:$second" to Drawings.webp,
            )

            kept.compare("delivery/pictures-saved", answer)
        }

        @Test
        fun `the same pictures again change nothing, and no phone hears of it`() {
            val card = newCards("again", 1).single()
            deliver("large:$card" to Drawings.png(2)).expect(200)
            val before = cursor()

            val again = deliver("large:$card" to Drawings.png(2))

            kept.compare("delivery/pictures-same-again", again)
            assertThat(cursor()).isEqualTo(before)
        }

        @Test
        fun `another picture is a change, also for phones`() {
            val card = newCards("other", 1).single()
            deliver("large:$card" to Drawings.png(3)).expect(200)

            val before = cursor()

            val answer = deliver("large:$card" to Drawings.png(4))
            val changes = phone.get("/changes/cards?cursor=$before").expect(200).json

            kept.compare("delivery/pictures-changed", answer)
            assertThat(changes.get("cards").values().map { it.get("id").asString() }).containsExactly(card)
        }

        @Test
        fun `the smallest and the longest sides are allowed`() {
            val (first, second, third) = newCards("limits", 3)

            val answer = deliver(
                "large:$first" to tiny,
                "small:$second" to Drawings.png(5, width = 3000, height = 16),
                "large:$third" to Drawings.png(6, width = 16, height = 3000),
            ).expect(200)

            assertThat(answer.json.get("added").asInt()).isEqualTo(3)
        }

        // The small picture that the server would make is 1 high, and it is checked as if it had been delivered.
        @Test
        fun `a large picture that is very wide is refused, although its own sides are allowed`() {
            val card = newCards("wide", 1).single()

            val answer = deliver("large:$card" to Drawings.png(5, width = 3000, height = 16))

            kept.compare("delivery/pictures-very-wide", answer)
        }
    }

    @Nested
    inner class SmallPictures {

        private fun smallOf(card: String): ByteArray =
            phone.get("/images/$card/small").expect(200).body

        @Test
        fun `one of its own wins over the one made in the same delivery`() {
            val card = newCards("same", 1).single()

            deliver("small:$card" to tiny, "large:$card" to Drawings.png(7)).expect(200)

            assertThat(smallOf(card)).isEqualTo(tiny)
        }

        @Test
        fun `one of its own wins also when it comes after the large one in the delivery`() {
            val card = newCards("after", 1).single()

            deliver("large:$card" to Drawings.png(8), "small:$card" to tiny).expect(200)

            assertThat(smallOf(card)).isEqualTo(tiny)
        }

        @Test
        fun `one of its own stays when a new large one comes later`() {
            val card = newCards("stays", 1).single()
            deliver("large:$card" to Drawings.png(9)).expect(200)
            deliver("small:$card" to tiny).expect(200)

            deliver("large:$card" to Drawings.png(10)).expect(200)

            assertThat(smallOf(card)).isEqualTo(tiny)
        }

        @Test
        fun `a made one is made again from a new large one`() {
            val card = newCards("made", 1).single()
            deliver("large:$card" to Drawings.png(11)).expect(200)
            val before = smallOf(card)

            deliver("large:$card" to Drawings.png(200)).expect(200)

            assertThat(smallOf(card)).isNotEqualTo(before)
        }
    }

    @Nested
    inner class RefusedFiles {

        /** A WebP file with a part that says that it moves. */
        private fun animated(): ByteArray {
            val part = "ANIM".toByteArray() + byteArrayOf(6, 0, 0, 0, 0, 0, 0, 0, 0, 0)
            val result = Drawings.webp + part
            val length = result.size - 8
            for (index in 0 until 4) {
                result[4 + index] = (length shr (8 * index)).toByte()
            }
            return result
        }

        @Test
        fun `every way a file can be refused`() {
            val cards = newCards("many", 180)
            val bad = listOf(
                "medium:${cards[0]}" to tiny,
                "large" to tiny,
                "large:moss1-001" to tiny,
                "large:en/moss1-999" to tiny,
                "large:ja/koke1-001" to tiny,
                "large:${cards[1]}" to "Not a picture".toByteArray(),
                "large:${cards[2]}" to Drawings.png(1).copyOf(200),
                "large:${cards[3]}" to Drawings.png(1, width = 15, height = 16),
                "large:${cards[4]}" to Drawings.png(1, width = 16, height = 15),
                "large:${cards[5]}" to Drawings.png(1, width = 3001, height = 16),
                "large:${cards[6]}" to Drawings.png(1, width = 16, height = 3001),
                "large:${cards[8]}" to animated(),
                "small:${cards[9]}" to tiny,
                "small:${cards[9]}" to tiny,
            )
            val good = cards.drop(10).map { "small:$it" to tiny }

            val answer = deliverer.deliverPictures(bad + good)

            kept.compare("delivery/pictures-refused-files", answer)
        }

        @Test
        fun `a file of more than 8 MB refuses the whole request`() {
            val card = newCards("heavy", 1).single()

            val answer = deliver("large:$card" to ByteArray(8 * 1024 * 1024 + 1))

            kept.compare("delivery/pictures-too-large-file", answer)
        }

        @Test
        fun `nothing is saved when too many are refused`() {
            val card = newCards("none", 1).single()

            val answer = deliver("large:$card" to tiny, "large:en/moss1-999" to tiny)

            kept.compare("delivery/pictures-too-many-refused", answer)
            phone.get("/images/$card/large").expect(404)
        }

        @Test
        fun `nothing is saved of a strict delivery with a refused file`() {
            val cards = newCards("strict", 20)
            val files = cards.map { "small:$it" to tiny } + ("large:en/moss1-999" to tiny)

            val answer = deliverer.deliverPictures(files, "?strict=true")

            kept.compare("delivery/pictures-strict", answer)
            phone.get("/images/${cards.first()}/small").expect(404)
        }
    }

    @Nested
    inner class RefusedRequests {

        @Test
        fun `something that isn't files`() {
            val answer = deliverer.post("/ingest/images", emptyMap<String, Any>())

            kept.compare("delivery/pictures-not-files", answer)
        }

        @Test
        fun `more than 200 files`() {
            val files = (1..201).map { "large:en/moss1-$it" to byteArrayOf(1) }

            kept.compare("delivery/pictures-too-many-files", deliverer.deliverPictures(files))
        }
    }
}
