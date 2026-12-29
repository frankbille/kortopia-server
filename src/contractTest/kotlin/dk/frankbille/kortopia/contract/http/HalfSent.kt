package dk.frankbille.kortopia.contract.http

import dk.frankbille.kortopia.contract.server.TestServer
import java.io.OutputStream
import java.net.Socket
import java.time.Duration

/** A delivery of sets of which only the first half has been sent. It has a connection of its own. */
class HalfSent(
    private val server: TestServer,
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
    }

    /** Files show it at once. A server that keeps deliveries in another way gets a moment to begin. */
    fun waitUntilItIsBeingReceived(deliveries: Int = 1) {
        val end = System.nanoTime() + A_MOMENT.toNanos()
        while (server.process.temporaryFileNames().size < deliveries && System.nanoTime() < end) {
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

    companion object {

        const val SETS = 200L

        private val A_MOMENT: Duration = Duration.ofSeconds(3)
    }
}
