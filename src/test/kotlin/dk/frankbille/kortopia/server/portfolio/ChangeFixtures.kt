package dk.frankbille.kortopia.server.portfolio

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
