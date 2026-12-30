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

/** What a copy is graded as. The numbers in the tests are invented. */
fun graded(
    company: String = "psa",
    grade: String = "9",
    number: String? = null,
): Map<String, Any> =
    buildMap {
        put("company", company)
        put("grade", grade)
        if (number != null) put("number", number)
    }

/** Takes the grading away. */
val NOT_GRADED = mapOf("company" to "")

fun add(
    copy: String = newId(),
    version: String = "normal",
    condition: String? = null,
    card: Any = pebblit(),
    id: String = newId(),
    grading: Map<String, Any>? = null,
) = change(
    "add",
    copy,
    id,
    "card" to card,
    "version" to version,
    "condition" to condition,
    "grading" to grading,
    "at" to AT,
)

fun alter(
    copy: String,
    version: String? = null,
    condition: String? = null,
    id: String = newId(),
    grading: Map<String, Any>? = null,
) = change("change", copy, id, "version" to version, "condition" to condition, "grading" to grading)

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
