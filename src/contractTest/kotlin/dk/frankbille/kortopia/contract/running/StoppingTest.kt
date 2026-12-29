package dk.frankbille.kortopia.contract.running

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.http.HalfSent
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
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
            val delivery = halfSent("arriving")

            val rest = CompletableFuture.supplyAsync {
                Thread.sleep(1000)
                delivery.sendTheRest()
            }
            val exitCode = server.process.stop()

            assertThat(exitCode).isEqualTo(143)
            assertThat(rest.join()).startsWith("HTTP/1.1 200")
            assertThat(savedSets("arriving")).isEqualTo(HalfSent.SETS)
        }

        @Test
        fun `a delivery that never comes to an end isn't saved at all`() {
            // Today the server waits half a minute for it, so Docker kills it first. Nothing is saved either way.
            val delivery = halfSent("stalled")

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
        HalfSent(server, "cut-off", deliverer).apply { waitUntilItIsBeingReceived() }.close()

        // The one that was cut off is thrown away when the server notices.
        server.waitUntil("no files are left") { server.process.temporaryFileNames().isEmpty() }
    }

    /** Starts the server if a test before has stopped it, and gives a new deliverer. */
    private fun running(): Client {
        if (!server.process.isRunning) {
            server.startAgain()
        }
        return server.newDeliverer()
    }

    private fun halfSent(name: String): HalfSent =
        HalfSent(server, name, running()).apply { waitUntilItIsBeingReceived() }

    private fun savedSets(name: String): Long =
        server.database.value("SELECT COUNT(*) FROM card_set WHERE id LIKE ?", "en/$name%") as Long

    private companion object {

        /** Docker kills what hasn't stopped by then. */
        val DOCKER_WAITS: Duration = Duration.ofSeconds(10)
    }
}
