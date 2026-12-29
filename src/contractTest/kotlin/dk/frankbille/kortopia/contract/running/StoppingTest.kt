package dk.frankbille.kortopia.contract.running

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.OutputStream
import java.net.Socket
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CompletableFuture

/** How the server stops when the container is stopped, and what it leaves behind. */
class StoppingTest {

    private val server = TestServer()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Stopping {

        @Test
        fun `it ends within 10 seconds with 143 when it is asked to`() {
            running()

            val began = System.nanoTime()
            val exitCode = server.process.stop()

            assertThat(exitCode).isEqualTo(143)
            assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(DOCKER_WAITS)
        }

        @Test
        fun `a delivery that comes to an end while the server stops is saved whole`() {
            val delivery = HalfSent("arriving", running())

            val rest = CompletableFuture.supplyAsync {
                Thread.sleep(1000)
                delivery.sendTheRest()
            }
            val exitCode = server.process.stop()

            assertThat(exitCode).isEqualTo(143)
            assertThat(rest.join()).startsWith("HTTP/1.1 200")
            assertThat(savedSets("arriving")).isEqualTo(SETS)
        }

        @Test
        fun `a delivery that never comes to an end isn't saved at all`() {
            // Today the server waits half a minute for it, so Docker kills it first. Nothing is saved either way.
            val delivery = HalfSent("stalled", running())

            val exitCode = server.process.stop()
            delivery.close()

            assertThat(exitCode).isEqualTo(143)
            assertThat(savedSets("stalled")).isZero()
        }
    }

    @Test
    fun `no files are left after deliveries, also refused and broken ones`() {
        val deliverer = running()

        MossHollow.deliverCards(deliverer)
        deliverer.deliver("/ingest/cards", listOf("not a card")).expect(422)
        deliverer.send(
            "POST",
            "/api/v1/ingest/cards",
            byteArrayOf(31, -117, 8, 0, 1, 2),
            "Content-Type" to "application/x-ndjson",
            "Content-Encoding" to "gzip",
        ).expect(400)
        deliverer.deliver("/ingest/cards", listOf("{}"), "Content-Type" to "text/plain").expect(400)
        deliverer.deliverPictures(listOf("large:en/moss1-001" to Drawings.png(120))).expect(200)
        deliverer.deliverPictures(listOf("large:en/moss1-001" to "no picture".toByteArray())).expect(422)
        HalfSent("cut-off", deliverer).close()

        // The one that was cut off is thrown away when the server notices.
        server.waitUntil("no files are left") { temporaryFiles().isEmpty() }
    }

    /** Starts the server if a test before has stopped it, and gives a new deliverer. */
    private fun running(): Client {
        if (!server.process.isRunning) {
            server.startAgain()
        }
        return server.newDeliverer()
    }

    /** The server may remove a file while they are listed, which `File` puts up with. */
    private fun temporaryFiles(): List<String> =
        server.process.temporaryFiles.toFile()
            .walk()
            .filter { it.isFile }
            .map { it.name }
            .toList()

    private fun savedSets(name: String): Long =
        server.database.value("SELECT COUNT(*) FROM card_set WHERE id LIKE ?", "en/$name%") as Long

    /** A delivery of sets of which only the first half has been sent. It has a connection of its own. */
    private inner class HalfSent(
        name: String,
        deliverer: Client,
    ) : AutoCloseable {

        private val socket = Socket("127.0.0.1", server.process.port)
        private val out: OutputStream = socket.getOutputStream()
        private val body = (1..SETS)
            .joinToString("") { """{"id":"en/$name$it","name":"Moss $it"}""" + "\n" }
            .toByteArray()

        init {
            val headers = listOf(
                "POST /api/v1/ingest/sets HTTP/1.1",
                "Host: 127.0.0.1",
                "Authorization: Bearer ${deliverer.key}",
                "Content-Type: application/x-ndjson",
                "Content-Length: ${body.size}",
                "Connection: close",
            )
            out.write(headers.joinToString("") { "$it\r\n" }.plus("\r\n").toByteArray())
            out.write(body, 0, body.size / 2)
            out.flush()
            waitUntilItIsBeingReceived()
        }

        /** A file shows it at once. A server that keeps the delivery in another way gets a moment to begin. */
        private fun waitUntilItIsBeingReceived() {
            val end = System.nanoTime() + A_MOMENT.toNanos()
            while (temporaryFiles().isEmpty() && System.nanoTime() < end) {
                Thread.sleep(20)
            }
        }

        /** Gives the first line of the answer. */
        fun sendTheRest(): String =
            socket.use {
                out.write(body, body.size / 2, body.size - body.size / 2)
                out.flush()
                it.getInputStream().bufferedReader().readLine().orEmpty()
            }

        override fun close() {
            socket.close()
        }
    }

    private companion object {

        const val SETS = 200L

        val A_MOMENT: Duration = Duration.ofSeconds(3)

        /** Docker kills what hasn't stopped by then. */
        val DOCKER_WAITS: Duration = Duration.ofSeconds(10)
    }
}
