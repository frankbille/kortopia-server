package dk.frankbille.kortopia.contract.http

import dk.frankbille.kortopia.contract.server.TestServer
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.util.zip.GZIPInputStream

/**
 * Somebody who talks to the server over HTTP, with the headers in [always]. Paths are those in `api/openapi.yaml`,
 * without `/api/v1`, and have to be percent-encoded already.
 */
class Client(
    private val server: TestServer,
    private val always: Map<String, String> = emptyMap(),
) {

    /** The key it sends. */
    val key: String
        get() = always.getValue("Authorization").removePrefix("Bearer ")

    /** What is in the only cookie it sends. */
    val cookie: String
        get() = always.getValue("Cookie").substringAfter('=')

    fun withKey(key: String): Client =
        with("Authorization", "Bearer $key")

    fun with(
        header: String,
        value: String,
    ): Client =
        Client(server, always + (header to value))

    fun signIn(
        login: String,
        password: String,
        device: String,
    ): Client {
        val session = post(
            "/auth/sign-in",
            mapOf("login" to login, "password" to password, "device" to device),
        ).expect(200)
        return withKey(session.text("key"))
    }

    fun get(
        path: String,
        vararg headers: Pair<String, String>,
    ): Answer =
        getAt("/api/v1$path", *headers)

    fun delete(path: String): Answer =
        send("DELETE", "/api/v1$path")

    /** [body] is anything that can be written as JSON, or a text that is sent as it is. */
    fun post(
        path: String,
        body: Any? = null,
    ): Answer =
        sendJson("POST", path, body)

    fun put(
        path: String,
        body: Any,
    ): Answer =
        sendJson("PUT", path, body)

    fun patch(
        path: String,
        body: Any,
    ): Answer =
        sendJson("PATCH", path, body)

    /** A delivery of lines. Each is anything that can be written as JSON, or a text that is sent as it is. */
    fun deliver(
        path: String,
        lines: List<Any>,
        vararg headers: Pair<String, String>,
    ): Answer =
        send(
            "POST",
            "/api/v1$path",
            lines.joinToString("\n", transform = ::written).toByteArray(),
            "Content-Type" to "application/x-ndjson",
            *headers,
        )

    /** A delivery of pictures: the name of each file, such as `large:en/moss1-001`, and its content. */
    fun deliverPictures(
        files: List<Pair<String, ByteArray>>,
        query: String = "",
    ): Answer =
        MultipartBody(files).let { body ->
            send("POST", "/api/v1/ingest/images$query", body.bytes, "Content-Type" to body.contentType)
        }

    /** For addresses that aren't under `/api/v1`. */
    fun getAt(
        address: String,
        vararg headers: Pair<String, String>,
    ): Answer =
        send("GET", address, null, *headers)

    fun send(
        method: String,
        address: String,
        body: ByteArray? = null,
        vararg headers: Pair<String, String>,
    ): Answer {
        val publisher = body?.let(HttpRequest.BodyPublishers::ofByteArray) ?: HttpRequest.BodyPublishers.noBody()
        val request = HttpRequest.newBuilder(URI(server.address + address))
            .method(method, publisher)
            .timeout(Duration.ofMinutes(2))
        (always + headers).forEach(request::setHeader)
        val response = http.send(request.build(), BodyHandlers.ofByteArray())
        val received = response.headers().map().mapKeys { it.key.lowercase() }
        val isPacked = received["content-encoding"] == listOf("gzip")
        return Answer(
            "$method $address",
            response.statusCode(),
            received,
            if (isPacked) GZIPInputStream(response.body().inputStream()).readAllBytes() else response.body(),
        )
    }

    private fun sendJson(
        method: String,
        path: String,
        body: Any?,
    ): Answer {
        if (body == null) {
            return send(method, "/api/v1$path")
        }
        return send(method, "/api/v1$path", written(body).toByteArray(), "Content-Type" to "application/json")
    }

    private fun written(value: Any): String =
        value as? String ?: Answer.mapper.writeValueAsString(value)

    private companion object {

        val http: HttpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
    }
}
