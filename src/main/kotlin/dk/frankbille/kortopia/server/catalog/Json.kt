package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.web.invalid
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import java.io.Writer
import java.security.MessageDigest

/*
 * Sets and cards are stored as the JSON the app gets, and answers are made by putting that text together. Everything that does so is here.
 */

/** [json], an object, with [fields] added at the end: `"a":1,"b":2`. */
fun extend(json: String, fields: String): String = when {
    fields.isEmpty() -> json
    json == "{}" -> "{$fields}"
    else -> json.dropLast(1) + "," + fields + "}"
}

/** The fields of an object, to add to another. */
fun fieldsOf(json: String): String = json.removeSurrounding("{", "}")

/** What the app calls a picture: the start of the checksum of its content. */
fun imageVersion(sha256: String): String = sha256.take(16)

/** A card as the app gets it: the stored [body], which pictures there are, and for a single card the [details] too. */
fun cardJson(body: String, small: String?, large: String?, details: String = "{}"): String {
    val images = listOfNotNull(
        small?.let { "\"small\":\"${imageVersion(it)}\"" },
        large?.let { "\"large\":\"${imageVersion(it)}\"" },
    ).joinToString(",")
    return extend(extend(body, "\"images\":{$images}"), fieldsOf(details))
}

/** Writes a JSON answer while it is made, so that a big one isn't first put together in memory. */
fun HttpServletResponse.writeText(type: String = "application/json", write: (Writer) -> Unit) {
    status = 200
    contentType = type
    characterEncoding = "UTF-8"
    val out = outputStream.writer(Charsets.UTF_8).buffered()
    write(out)
    out.flush()
}

fun Writer.array(items: Iterable<String>) {
    write("[")
    items.forEachIndexed { index, item ->
        if (index > 0) write(",")
        write(item)
    }
    write("]")
}

/**
 * Sets the headers for an answer that may be kept, and says whether the caller already has it. Then it is answered with 304, and the
 * body need not be made.
 */
fun alreadyHas(request: HttpServletRequest, response: HttpServletResponse, etag: String, cacheControl: String): Boolean {
    response.setHeader(HttpHeaders.ETAG, etag)
    response.setHeader(HttpHeaders.CACHE_CONTROL, cacheControl)
    val wanted = etag.removePrefix("W/")
    val has = request.getHeaders(HttpHeaders.IF_NONE_MATCH).asSequence().flatMap { it.split(',') }
        .any { it.trim() == "*" || it.trim().removePrefix("W/") == wanted }
    if (has) response.status = HttpServletResponse.SC_NOT_MODIFIED
    return has
}

fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

/** A weak ETag from everything that changes when the answer does. */
fun weakEtag(vararg parts: Any): String = "W/\"${sha256(parts.joinToString("|").toByteArray()).take(20)}\""

private val LANGUAGE = Regex("[a-z]{2,3}(-[a-z0-9]{2,8})*")
private val ID = Regex("[a-z]{2,3}(-[a-z0-9]{2,8})*/(?!\\.{1,2}$)[^/;\\\\\\s\\p{Z}\\p{Cc}\\p{Cs}]{1,100}")

fun isLanguage(text: String): Boolean = text.length <= 120 && LANGUAGE.matches(text)

/** A card or set id, as `CardId` in the contract. It must be possible to ask for it by its address. */
fun isId(text: String): Boolean = text.length <= 120 && ID.matches(text)

/** The languages that were asked for, each once and in the same order every time. Empty means all. */
fun languages(asked: List<String>?): List<String> {
    val languages = asked.orEmpty().distinct().sorted()
    if (!languages.all(::isLanguage)) throw invalid("A language is such as en, ja or zh-tw")
    return languages
}
