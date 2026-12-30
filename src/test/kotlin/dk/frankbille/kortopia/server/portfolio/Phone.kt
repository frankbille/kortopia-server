package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import org.assertj.core.api.Assertions.assertThat
import tools.jackson.databind.JsonNode

/** Does what the app does: keeps the copies and the cursor, and takes in the answers. */
class Phone(
    val client: Client,
) {
    val copies = HashMap<String, Local>()
    var cursor: String? = null
    var refused = listOf<JsonNode>()

    fun send(
        changes: List<Any> = emptyList(),
        limit: Int? = null,
        wrong: Boolean = false,
    ): Answer {
        val body =
            buildMap {
                cursor?.let { put("cursor", it) }
                limit?.let { put("limit", it) }
                put("changes", changes)
            }
        return client.post("/portfolio/sync", body, wrong)
    }

    /** Sends, and reads until there is no more. Returns the refused changes. */
    fun sync(
        vararg changes: Map<String, Any>,
        limit: Int? = null,
    ): List<JsonNode> = syncAll(changes.toList(), limit)

    fun syncAll(
        changes: List<Any>,
        limit: Int? = null,
        wrong: Boolean = false,
    ): List<JsonNode> {
        var answer = send(changes, limit, wrong)
        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        refused = answer["refused"].toList()
        while (true) {
            take(answer)
            if (!answer["more"].asBoolean()) return refused
            answer = send(limit = limit)
            assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        }
    }

    fun take(answer: Answer) {
        for (copy in answer["copies"]) {
            copies[copy.get("id").asString()] =
                Local(
                    copy.get("card").get("id").asString(),
                    copy.get("version").asString(),
                    copy.get("condition").asString(),
                    copy.get("grading")?.properties()?.associate { it.key to it.value.asString() },
                )
        }
        for (id in answer["removed"]) copies.remove(id.asString())
        cursor = answer["cursor"].asString()
    }

    /** All of the portfolio as the server has it now. */
    fun fresh(): Map<String, Local> = Phone(client).also { it.sync() }.copies
}
