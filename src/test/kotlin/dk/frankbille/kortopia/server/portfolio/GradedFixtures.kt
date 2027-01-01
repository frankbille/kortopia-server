package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import org.assertj.core.api.Assertions.assertThat
import tools.jackson.databind.JsonNode

// For the tests of the value of each day with graded prices. Everything is made up.

/** A line as it is delivered to `/ingest/graded-prices`. */
fun gradedPrice(
    card: Int,
    market: Long?,
    grade: String = "9",
    company: String = "psa",
    version: String = "normal",
    low: Long? = null,
): Map<String, Any?> =
    buildMap {
        put("card", "en/moss-$card")
        put("version", version)
        put("company", company)
        put("grade", grade)
        if (market != null) put("market", market)
        if (low != null) put("low", low)
    }

/** A delivery of graded prices of one source on one day. */
fun Server.gradedPrices(
    day: String,
    vararg lines: Map<String, Any?>,
    source: String = "slabsales",
    currency: String = "USD",
) {
    val answer =
        sync().deliver("/ingest/graded-prices?source=$source&currency=$currency&day=$day&strict=true", lines.toList())
    assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
}

/** As [news], with graded prices. */
fun Server.gradedNews(
    client: Client,
    cursor: String? = null,
    limit: Int? = null,
): News {
    settled()
    val days = ArrayList<JsonNode>()
    var next = cursor
    while (true) {
        val query = listOfNotNull("graded=true", next?.let { "cursor=$it" }, limit?.let { "limit=$it" })
        val answer = client.get("/portfolio/values?${query.joinToString("&")}")
        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        days += answer["days"].toList()
        next = answer["cursor"].asString()
        if (!answer["more"].asBoolean()) return News(days, next)
    }
}

/** A part of `graded` as the tests compare them. The defaults are one copy and a day like the one before. */
data class Part(
    val value: Long,
    val copies: Int = 1,
    val fromPrices: Long? = 0,
    val fromCards: Long? = 0,
)

/** The first day has nothing to be compared with. */
fun firstPart(
    value: Long,
    copies: Int = 1,
) = Part(value, copies, null, null)

/** By source and currency, in the order they came. */
fun JsonNode.parts(): List<Pair<String, Part>> =
    get("graded").toList().map {
        "${it.get("source").asString()} ${it.get("currency").asString()}" to
            Part(
                it.get("value").asLong(),
                it.get("copies").asInt(),
                it.get("fromPrices")?.asLong(),
                it.get("fromCards")?.asLong(),
            )
    }

/** By day of June, of cardmarket in EUR. */
val News.juneParts: Map<Int, List<Pair<String, Part>>>
    get() =
        days
            .filter { it.get("source").asString() == "cardmarket" && it.get("currency").asString() == "EUR" }
            .associate {
                it
                    .get("day")
                    .asString()
                    .takeLast(2)
                    .toInt() to it.parts()
            }
