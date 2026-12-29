package dk.frankbille.kortopia.contract.world

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/** Gives out invented exchange rates, in a file of the same kind as the European Central Bank's. */
class PretendBank(
    private val days: Map<String, Map<String, String>>,
) : AutoCloseable {

    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    val address = "http://127.0.0.1:${http.address.port}/rates.xml"

    /** The headers of each request it got, as `Name: value`. */
    val requests = CopyOnWriteArrayList<List<String>>()

    init {
        http.createContext("/rates.xml") { exchange ->
            requests += exchange.requestHeaders.flatMap { (name, values) -> values.map { "$name: $it" } }
            val bytes = file().toByteArray()
            exchange.responseHeaders.set("Content-Type", "text/xml")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
    }

    override fun close() {
        http.stop(0)
    }

    private fun file(): String =
        buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            append("""<gesmes:Envelope xmlns:gesmes="http://www.gesmes.org/xml/2002-08-01" """)
            appendLine("""xmlns="http://www.ecb.int/vocabulary/2002-08-01/eurofxref">""")
            appendLine("<Cube>")
            // The newest first, as in the bank's own file.
            for ((day, rates) in days.toSortedMap().reversed()) {
                appendLine("""<Cube time="$day">""")
                rates.forEach { (currency, rate) -> appendLine("""<Cube currency="$currency" rate="$rate"/>""") }
                appendLine("</Cube>")
            }
            appendLine("</Cube>")
            appendLine("</gesmes:Envelope>")
        }
}
