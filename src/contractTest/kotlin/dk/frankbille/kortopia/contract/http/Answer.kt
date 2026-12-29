package dk.frankbille.kortopia.contract.http

import org.assertj.core.api.Assertions.assertThat
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** What the server answered, and to what. [body] is unpacked if it came as gzip. */
class Answer(
    val request: String,
    val status: Int,
    val headers: Map<String, List<String>>,
    val body: ByteArray,
) {

    val text: String
        get() = String(body)

    val json: JsonNode by lazy { mapper.readTree(body) }

    /** For answers with a line of JSON for each thing. */
    val lines: List<JsonNode>
        get() = text.lines().filter { it.isNotBlank() }.map(mapper::readTree)

    fun header(name: String): String? =
        headers[name.lowercase()]?.joinToString(", ")

    /** The text of a field. */
    fun text(field: String): String =
        (json.get(field) ?: error("There is no '$field' in $this")).asString()

    fun expect(status: Int): Answer {
        assertThat(this.status).describedAs(toString()).isEqualTo(status)
        return this
    }

    override fun toString(): String =
        "$request: $status ${text.take(1000)}"

    companion object {

        val mapper: JsonMapper = JsonMapper.builder().build()
    }
}
