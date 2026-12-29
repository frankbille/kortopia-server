package dk.frankbille.kortopia.server

import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.util.zip.GZIPInputStream

/** Somebody who talks to the server. Every answer is checked against the contract. Paths are without `/api/v1`. */
class Client(
    private val server: Server,
    val key: String?,
) {

    fun get(
        path: String,
        vararg headers: Pair<String, String>,
    ) = send("GET", path, null, null, *headers)

    fun delete(path: String) = send("DELETE", path, null, null)

    /** [body] is anything that Jackson can write: a map, a list... It must follow the contract unless [wrong]. */
    fun post(
        path: String,
        body: Any? = null,
        wrong: Boolean = false,
    ) = sendJson("POST", path, body, wrong)

    fun put(
        path: String,
        body: Any,
        wrong: Boolean = false,
    ) = sendJson("PUT", path, body, wrong)

    fun patch(
        path: String,
        body: Any,
        wrong: Boolean = false,
    ) = sendJson("PATCH", path, body, wrong)

    /** A delivery of lines. Each is a map, or a text that is sent as it is. */
    fun deliver(
        path: String,
        lines: List<Any>,
        vararg headers: Pair<String, String>,
    ) = send(
        "POST",
        path,
        lines
            .joinToString("\n") {
                it as? String ?: Answer.mapper.writeValueAsString(it)
            }.toByteArray(),
        "application/x-ndjson",
        *headers,
    )

    private fun sendJson(
        method: String,
        path: String,
        body: Any?,
        wrong: Boolean,
    ): Answer {
        val text = body?.let { it as? String ?: Answer.mapper.writeValueAsString(it) }
        if (text != null && !wrong) Contract.checkRequest(method, path.substringBefore('?'), text)
        return send(method, path, text?.toByteArray(), "application/json")
    }

    fun send(
        method: String,
        path: String,
        body: ByteArray?,
        contentType: String?,
        vararg headers: Pair<String, String>,
    ): Answer {
        val request =
            HttpRequest
                .newBuilder(URI("http://localhost:${server.port}/api/v1$path"))
                .method(
                    method,
                    body?.let(HttpRequest.BodyPublishers::ofByteArray) ?: HttpRequest.BodyPublishers.noBody(),
                ).header("Accept-Encoding", "gzip")
                .timeout(Duration.ofSeconds(60))
        if (key != null) request.header("Authorization", "Bearer $key")
        if (contentType != null && body != null) request.header("Content-Type", contentType)
        headers.forEach { (name, value) -> request.header(name, value) }
        val response = Server.http.send(request.build(), BodyHandlers.ofByteArray())
        val zipped = response.headers().firstValue("Content-Encoding").orElse("") == "gzip"
        val bytes =
            if (zipped) {
                GZIPInputStream(
                    ByteArrayInputStream(response.body()),
                ).readAllBytes()
            } else {
                response.body()
            }
        Contract.check(
            method,
            path.substringBefore('?'),
            response.statusCode(),
            response.headers().firstValue("Content-Type").orElse(null),
            bytes,
        )
        return Answer(response.statusCode(), response.headers(), bytes)
    }
}
