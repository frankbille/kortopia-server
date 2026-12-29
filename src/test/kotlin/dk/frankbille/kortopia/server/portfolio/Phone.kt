package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import org.assertj.core.api.Assertions.assertThat
import tools.jackson.databind.JsonNode
import java.util.UUID

fun newId() = UUID.randomUUID().toString()

/** An invented card. */
fun pebblit(number: Int = 1) =
    mapOf(
        "id" to "en/moss-$number",
        "name" to "Pebblit",
        "number" to "$number",
        "setID" to "moss",
        "setName" to "Moss Hollow",
        "versions" to listOf("normal", "reverse"),
    )

const val AT = 1_900_000_000_000L

fun add(
    copy: String = newId(),
    version: String = "normal",
    condition: String? = null,
    card: Any = pebblit(),
    id: String = newId(),
) = change("add", copy, id, "card" to card, "version" to version, "condition" to condition, "at" to AT)

fun alter(
    copy: String,
    version: String? = null,
    condition: String? = null,
    id: String = newId(),
) = change("change", copy, id, "version" to version, "condition" to condition)

fun remove(
    copy: String,
    id: String = newId(),
) = change("remove", copy, id, "at" to AT + 1)

fun restore(
    copy: String,
    id: String = newId(),
) = change("restore", copy, id)

fun change(
    type: String,
    copy: String,
    id: String,
    vararg fields: Pair<String, Any?>,
): Map<String, Any> =
    buildMap {
        put("id", id)
        put("type", type)
        put("copy", copy)
        for ((name, value) in fields) if (value != null) put(name, value)
    }

/** Of an import. */
fun entry(
    id: String = newId(),
    quantity: Int = 1,
    version: String = "normal",
    card: Any = pebblit(),
) = mapOf("id" to id, "card" to card, "version" to version, "quantity" to quantity, "addedAt" to AT)

val Map<String, Any>.copyId get() = get("copy") as String

data class Local(
    val card: String,
    val version: String,
    val condition: String,
)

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
                )
        }
        for (id in answer["removed"]) copies.remove(id.asString())
        cursor = answer["cursor"].asString()
    }

    /** All of the portfolio as the server has it now. */
    fun fresh(): Map<String, Local> = Phone(client).also { it.sync() }.copies
}
