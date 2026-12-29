package dk.frankbille.kortopia.server.rate

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.util.TreeMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

// Everything here is made up.

val USUAL = mapOf("DKK" to "8.0", "USD" to "1.25", "JPY" to "200")

/** A file in the shape of the bank's, the newest day first. A rate is written just as it is given. */
fun bankXml(days: List<Pair<String, Map<String, String>>>): String =
    """<?xml version="1.0" encoding="UTF-8"?>
<gesmes:Envelope xmlns:gesmes="http://www.gesmes.org/xml/2002-08-01"
    xmlns="http://www.ecb.int/vocabulary/2002-08-01/eurofxref">
<gesmes:subject>Reference rates</gesmes:subject>
<gesmes:Sender><gesmes:name>An invented bank</gesmes:name></gesmes:Sender>
<Cube>
""" +
        days.sortedByDescending { it.first }.joinToString("") { (day, rates) ->
            "<Cube time=\"$day\">" +
                rates.entries.joinToString("") { (currency, rate) -> "<Cube currency=\"$currency\" rate=\"$rate\"/>" } +
                "</Cube>\n"
        } + "</Cube>\n</gesmes:Envelope>\n"

/** A source of exchange rates on this computer. It counts what it is asked, and can be told to misbehave. */
class FakeBank : AutoCloseable {

    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val threads = Executors.newVirtualThreadPerTaskExecutor()
    val url = "http://127.0.0.1:${http.address.port}/eurofxref.xml"

    val days = TreeMap<String, Map<String, String>>()
    val requests = CopyOnWriteArrayList<Asked>()
    var status = 200

    /** Sent instead of the days. */
    var body: String? = null
    var lastModified: String? = null
    var location: String? = null

    /** Sends a file that never ends. */
    var endless = false

    init {
        http.createContext("/", ::answer)
        http.executor = threads
        http.start()
    }

    fun publish(
        vararg published: String,
        rates: Map<String, String> = USUAL,
    ) = published.forEach { days[it] = rates }

    private fun answer(exchange: HttpExchange) =
        exchange.use {
            val headers =
                it.requestHeaders.entries.associate { (name, values) ->
                    name.lowercase() to values.joinToString()
                }
            requests +=
                Asked(it.requestMethod, it.requestURI.path, it.requestURI.query, headers, it.requestBody.readAllBytes())
            lastModified?.let { time -> it.responseHeaders.set("Last-Modified", time) }
            location?.let { to -> it.responseHeaders.set("Location", to) }
            if (lastModified != null &&
                headers["if-modified-since"] == lastModified
            ) {
                return@use it.sendResponseHeaders(304, -1)
            }
            if (endless) {
                it.sendResponseHeaders(status, 0)
                val more = ByteArray(64 * 1024) { ' '.code.toByte() }
                try {
                    while (true) it.responseBody.write(more)
                } catch (_: IOException) {
                    return@use // the server has had enough
                }
            }
            val bytes = (body ?: bankXml(days.toList())).toByteArray()
            it.responseHeaders.set("Content-Type", "text/xml")
            it.sendResponseHeaders(status, bytes.size.toLong())
            try {
                it.responseBody.write(bytes)
            } catch (_: IOException) {
                // A file that is too large isn't read to its end.
            }
        }

    override fun close() {
        http.stop(0)
        threads.shutdownNow()
    }
}
