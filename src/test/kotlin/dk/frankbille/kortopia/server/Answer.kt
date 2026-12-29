package dk.frankbille.kortopia.server

import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.net.http.HttpHeaders

class Answer(
    val status: Int,
    val headers: HttpHeaders,
    val bytes: ByteArray,
) {

    val text get() = String(bytes)
    val json: JsonNode by lazy { mapper.readTree(bytes) }

    operator fun get(field: String): JsonNode = json.get(field) ?: error("No $field in $text")

    val lines: List<JsonNode> get() = text.lines().filter { it.isNotBlank() }.map(mapper::readTree)

    companion object {

        val mapper = ObjectMapper()
    }
}
