package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/** For deliveries that aren't lines of text, as the tests send them otherwise. */
object RawDelivery {

    fun send(
        deliverer: Client,
        path: String,
        body: ByteArray,
        encoding: String? = null,
        type: String = "application/x-ndjson",
    ): Answer {
        val headers = listOfNotNull(
            "Content-Type" to type,
            encoding?.let { "Content-Encoding" to it },
        )
        return deliverer.send("POST", "/api/v1$path", body, *headers.toTypedArray())
    }

    fun gzip(content: ByteArray): ByteArray {
        val result = ByteArrayOutputStream()
        GZIPOutputStream(result).use { it.write(content) }
        return result.toByteArray()
    }
}
