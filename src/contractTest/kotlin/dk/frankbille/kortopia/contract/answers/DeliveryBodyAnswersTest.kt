package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.http.HalfSent
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.zip.GZIPOutputStream

/** How the lines of a delivery are sent, and read. */
class DeliveryBodyAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()
    private lateinit var deliverer: Client

    @BeforeAll
    fun fill() {
        deliverer = server.newDeliverer()
    }

    @AfterAll
    fun stop() {
        server.close()
    }

    private fun line(id: String): ByteArray =
        """{"id":"$id","name":"Lichen"}""".toByteArray()

    private fun send(
        body: ByteArray,
        encoding: String? = null,
        type: String = "application/x-ndjson",
        path: String = "/ingest/sets",
    ): Answer =
        RawDelivery.send(deliverer, path, body, encoding, type)

    @Nested
    inner class Read {

        @Test
        fun `lines can come as gzip`() {
            kept.compare("delivery/gzip", send(RawDelivery.gzip(line("en/packed1")), encoding = "gzip"))
        }

        @Test
        fun `identity is no packing`() {
            send(line("en/plain1"), encoding = "identity").expect(200)
        }

        @Test
        fun `the type can have a charset`() {
            send(line("en/typed1"), type = "application/x-ndjson; charset=utf-8").expect(200)
        }

        @Test
        fun `blank lines and a mark at the start are passed over, but counted`() {
            val body = "\uFEFF" + String(line("en/mark1")) + "\r\n\n   \nnot JSON\n"

            val answer = send(body.toByteArray(), path = "/ingest/sets?strict=true")

            kept.compare("delivery/blank-lines-and-mark", answer)
        }

        @Test
        fun `a line that isn't UTF-8 is refused`() {
            val body = byteArrayOf(0xC3.toByte(), 0x28, '\n'.code.toByte()) + line("en/utf1")

            kept.compare("delivery/not-utf8", send(body, path = "/ingest/sets?strict=true"))
        }

        @Test
        fun `nothing at all is a delivery too`() {
            kept.compare("delivery/empty", send(ByteArray(0)))
        }
    }

    @Nested
    inner class OthersMeanwhile {

        /** The server has 10 connections to the database. A delivery that is arriving must not hold one. */
        @Test
        fun `half-sent deliveries don't stop others`() {
            val phone = server.administrator()
            val hanging = (1..12).map { HalfSent(server, "hanging$it", deliverer) }
            try {
                hanging.last().waitUntilItIsBeingReceived(hanging.size)

                val me = timed { phone.get("/me").expect(200) }
                val delivery = timed { send(line("en/meanwhile1")).expect(200) }

                assertThat(me).isLessThan(SOON)
                assertThat(delivery).isLessThan(SOON)
            } finally {
                hanging.forEach(HalfSent::close)
            }
        }

        private fun timed(work: () -> Unit): Duration {
            val began = System.nanoTime()
            work()
            return Duration.ofNanos(System.nanoTime() - began)
        }
    }

    @Nested
    inner class Refused {

        @Test
        fun `another type than lines of JSON`() {
            kept.compare("delivery/wrong-type", send(line("en/wrong1"), type = "application/json"))
        }

        @Test
        fun `files where lines belong`() {
            val answer = send(line("en/wrong2"), type = "multipart/form-data; boundary=x")

            // Refused by its type alone, before the server adds the headers that every other answer has.
            kept.compare("delivery/files-as-lines", answer, hasSecurityHeaders = false)
        }

        @Test
        fun `another packing than gzip`() {
            kept.compare("delivery/unknown-encoding", send(line("en/wrong3"), encoding = "br"))
        }

        @Test
        fun `gzip that isn't gzip`() {
            kept.compare("delivery/broken-gzip", send(line("en/wrong4"), encoding = "gzip"))
        }

        @Test
        fun `gzip that is cut off`() {
            val packed = RawDelivery.gzip(line("en/wrong5"))

            val answer = send(packed.copyOf(packed.size - 10), encoding = "gzip")

            kept.compare("delivery/cut-off-gzip", answer)
        }

        @Test
        fun `fewer removals than none`() {
            val answer = send(line("en/wrong6"), path = "/ingest/sets?allowRemovals=-1")

            kept.compare("delivery/negative-removals", answer)
        }

        @Test
        fun `fewer removals than none, of cards`() {
            val answer = send(line("en/wrong7"), path = "/ingest/cards?allowRemovals=-1")

            assertThat(answer.expect(400).text("code")).isEqualTo("invalid")
        }

        @Test
        fun `more than 500,000 lines`() {
            val lines = RawDelivery.gzip(ByteArray(500_001) { '\n'.code.toByte() })
            val prices = "/ingest/prices?source=moss&currency=EUR&day=2024-06-10"

            kept.compare("delivery/too-many-lines", send(lines, encoding = "gzip"))
            kept.compare("delivery/too-many-cards", send(lines, encoding = "gzip", path = "/ingest/cards"))
            kept.compare("delivery/too-many-prices", send(lines, encoding = "gzip", path = prices))
        }

        @Test
        fun `500,000 lines are allowed`() {
            send(RawDelivery.gzip(ByteArray(500_000) { '\n'.code.toByte() }), encoding = "gzip").expect(200)
        }

        @Test
        fun `more than a gigabyte unpacked`() {
            val packed = ByteArrayOutputStream()
            val megabyte = ByteArray(1024 * 1024)
            GZIPOutputStream(packed).use { output -> repeat(1025) { output.write(megabyte) } }

            kept.compare("delivery/too-large-unpacked", send(packed.toByteArray(), encoding = "gzip"))
        }
    }

    private companion object {

        val SOON: Duration = Duration.ofSeconds(5)
    }
}
