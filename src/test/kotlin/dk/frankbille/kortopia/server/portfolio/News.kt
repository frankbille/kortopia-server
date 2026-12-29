package dk.frankbille.kortopia.server.portfolio

import tools.jackson.databind.JsonNode

/** What came since a cursor, and the cursor to ask with next time. */
class News(
    val days: List<JsonNode>,
    val cursor: String,
) {
    /** By source, currency and day. */
    val byName get() = days.associate { it.name() to it.toDay() }

    /** By day of June, of cardmarket in EUR. */
    val june: Map<Int, Day>
        get() =
            days
                .filter { it.get("source").asString() == "cardmarket" && it.get("currency").asString() == "EUR" }
                .associate {
                    val day = it.get("day").asString()
                    check(day.startsWith("2030-06-")) { day }
                    day.takeLast(2).toInt() to it.toDay()
                }
}
