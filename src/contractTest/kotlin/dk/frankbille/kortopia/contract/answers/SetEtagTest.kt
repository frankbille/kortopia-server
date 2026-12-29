package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/** When the ETags of `/sets` and of a set become others. Each test has sets of its own. */
class SetEtagTest {

    private val server = TestServer()
    private val count = AtomicInteger()
    private lateinit var deliverer: Client
    private lateinit var phone: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
        phone = server.administrator()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun deliver(
        kind: String,
        line: Map<String, Any>,
    ) {
        deliverer.deliver("/ingest/$kind", listOf(line)).expect(200)
    }

    private fun set(
        id: String,
        name: String = "Sedge",
    ) =
        mapOf("id" to id, "name" to name)

    private fun card(
        set: String,
        name: String = "Sedgeling",
    ) =
        mapOf("id" to "$set-1", "set" to set, "name" to name, "number" to "1")

    /** A new set with one card. */
    private fun newSet(): String {
        val id = "en/sedge${count.incrementAndGet()}"
        deliver("sets", set(id))
        deliver("cards", card(id))
        return id
    }

    private fun etag(path: String): String =
        phone.get(path).expect(200).header("ETag")!!

    private fun etagsOf(set: String): List<String> =
        listOf(etag("/sets"), etag("/sets/$set"))

    @Nested
    inner class TheyBecomeOthers {

        @Test
        fun `when a set changes`() {
            val set = newSet()
            val before = etagsOf(set)

            deliver("sets", set(set, name = "Tall Sedge"))

            assertThat(etagsOf(set)).doesNotContainAnyElementsOf(before)
        }
    }

    @Nested
    inner class TheEtagOfTheSetBecomesAnother {

        @Test
        fun `when a card changes`() {
            val set = newSet()
            val before = etag("/sets/$set")

            deliver("cards", card(set, name = "Old Sedgeling"))

            assertThat(etag("/sets/$set")).isNotEqualTo(before)
        }

        @Test
        fun `when a card is removed`() {
            val set = newSet()
            val before = etag("/sets/$set")

            deliver("cards", mapOf("id" to "$set-1", "removed" to true))

            assertThat(etag("/sets/$set")).isNotEqualTo(before)
        }

        @Test
        fun `when a card moves to another set, for both sets`() {
            val from = newSet()
            val to = newSet()
            val beforeFrom = etag("/sets/$from")
            val beforeTo = etag("/sets/$to")

            deliver("cards", card(from) + ("set" to to))

            assertThat(etag("/sets/$from")).isNotEqualTo(beforeFrom)
            assertThat(etag("/sets/$to")).isNotEqualTo(beforeTo)
        }

        @Test
        fun `when a picture comes`() {
            val set = newSet()
            val before = etag("/sets/$set")

            deliverer.deliverPictures(listOf("large:$set-1" to Drawings.png(10))).expect(200)

            assertThat(etag("/sets/$set")).isNotEqualTo(before)
        }
    }

    @Nested
    inner class TheyStay {

        @Test
        fun `when the same is delivered again`() {
            val set = newSet()
            val before = etagsOf(set)

            deliver("sets", set(set))
            deliver("cards", card(set))

            assertThat(etagsOf(set)).isEqualTo(before)
        }
    }
}
