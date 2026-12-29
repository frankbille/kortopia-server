package dk.frankbille.kortopia.server.portfolio

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueService
import org.assertj.core.api.Assertions.assertThat
import tools.jackson.databind.JsonNode
import java.time.Instant

// For the tests of the value of each day. Everything is made up. Today is 2030-06-15, and most
// tests stay in that month.

fun june(day: Int) = "2030-06-%02d".format(day)

fun time(text: String) = Instant.parse(text).toEpochMilli()

fun at(
    day: Int,
    clock: String = "10:00:00",
) = time("${june(day)}T${clock}Z")

/** A copy that was added on the phone at [at]. */
fun have(
    at: Long,
    card: Int = 1,
    version: String = "normal",
    copy: String = newId(),
    condition: String? = null,
) = change("add", copy, newId(), "card" to pebblit(card), "version" to version, "condition" to condition, "at" to at)

fun altered(
    copy: String,
    at: Long?,
    version: String? = null,
    condition: String? = null,
) = change("change", copy, newId(), "version" to version, "condition" to condition, "at" to at)

fun gone(
    copy: String,
    at: Long,
) = change("remove", copy, newId(), "at" to at)

/** Sends changes that all have to be taken. */
fun Phone.does(vararg changes: Map<String, Any>) = assertThat(sync(*changes)).isEmpty()

/** A day as the tests compare them. The defaults are one priced copy and a day like the one before. */
data class Day(
    val value: Long,
    val copies: Int = 1,
    val unpriced: Int = 0,
    val older: Int = 0,
    val fromPrices: Long? = 0,
    val fromCards: Long? = 0,
)

/** The first day has nothing to be compared with. */
fun first(
    value: Long,
    copies: Int = 1,
    unpriced: Int = 0,
    older: Int = 0,
) = Day(value, copies, unpriced, older, null, null)

fun JsonNode.toDay() =
    Day(
        get("value").asLong(),
        get("copies").asInt(),
        get("unpriced").asInt(),
        get("olderPrice").asInt(),
        get("fromPrices")?.asLong(),
        get("fromCards")?.asLong(),
    )

fun JsonNode.name() = "${get("source").asString()} ${get("currency").asString()} ${get("day").asString()}"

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

/** Waits for the server to be done, and reads until there is no more. */
fun Server.news(
    client: Client,
    cursor: String? = null,
    limit: Int? = null,
): News {
    settled()
    val days = ArrayList<JsonNode>()
    var next = cursor
    while (true) {
        val query = listOfNotNull(next?.let { "cursor=$it" }, limit?.let { "limit=$it" }).joinToString("&")
        val answer = client.get("/portfolio/values?$query")
        assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
        days += answer["days"].toList()
        next = answer["cursor"].asString()
        if (!answer["more"].asBoolean()) return News(days, next)
    }
}

/** Marks every portfolio to be worked out from the beginning of time. */
fun Server.recalculate() {
    jdbcTemplate.update("UPDATE portfolio_value_work SET from_day = 0, marks = marks + 1")
    bean<PortfolioValueService>().wake()
    settled()
}

/** Three cards, and the one who delivers. */
fun Server.withCards(): Client =
    sync().also {
        it.sets(set("en/moss"))
        it.cards(card("en/moss-1"), card("en/moss-2"), card("en/moss-3"))
    }

/** The same amount for card 1 on each of these days of June. */
fun Client.daily(
    vararg days: Int,
    market: Long = 100,
) = days.forEach { prices(june(it), price("en/moss-1", market)) }
