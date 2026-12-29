package dk.frankbille.kortopia.server.rate

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.springframework.stereotype.Component
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val BANK_FILE = "https://www.ecb.europa.eu/stats/eurofxref/eurofxref-hist-90d.xml"
private const val LARGEST_FILE_IN_BYTES = 2L * 1024 * 1024
private const val SECONDS_TO_CONNECT = 10L
private const val SECONDS_FOR_THE_ANSWER = 30L

/** Asks the bank for its file over HTTP. Nothing is sent but the request itself. */
@Component
class BankClient(
    properties: KortopiaProperties,
) {

    private val source = URI(properties.exchangeRatesUrl.ifBlank { BANK_FILE })

    /** @param ifModifiedSince what the bank said about the file that was read last, if anything */
    fun requestFile(ifModifiedSince: String?): HttpResponse<ByteArray> {
        val request =
            HttpRequest
                .newBuilder(source)
                .header("Accept", "application/xml, text/xml")
        ifModifiedSince?.let { request.header("If-Modified-Since", it) }
        return send(request.build())
    }

    private fun send(request: HttpRequest): HttpResponse<ByteArray> {
        // For one request a day there is no reason to keep it. It follows no redirects.
        val client =
            HttpClient
                .newBuilder()
                .connectTimeout(Duration.ofSeconds(SECONDS_TO_CONNECT))
                .build()
        try {
            // The time is for all of it, also a file that comes one byte at a time.
            val body = BodyHandlers.limiting(BodyHandlers.ofByteArray(), LARGEST_FILE_IN_BYTES)
            return client
                .sendAsync(request, body)
                .get(SECONDS_FOR_THE_ANSWER, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw e.cause as? IOException ?: IOException(e.cause)
        } catch (_: TimeoutException) {
            throw IOException("no whole answer within $SECONDS_FOR_THE_ANSWER seconds")
        } finally {
            client.shutdownNow()
        }
    }
}
