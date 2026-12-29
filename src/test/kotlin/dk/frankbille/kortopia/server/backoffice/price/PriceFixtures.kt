package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.fixture.prices
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import java.time.LocalDate

// What the tests of the pages about prices share. Everything is made up.

/** A day in June 2030. The clock stands on the 15th, so the 14th is the newest that is expected. */
internal fun june(day: Int): String = LocalDate.of(2030, 6, day).toString()

/** `en/moss1-001`, `en/moss1-002`... */
internal fun ids(
    count: Int,
    set: String = "en/moss1",
) = (1..count).map { "$set-${it.toString().padStart(3, '0')}" }

internal fun Client.library(
    count: Int,
    set: String = "en/moss1",
): List<String> {
    sets(set(set))
    return ids(count, set).also { all -> cards(*all.map { card(it) }.toTypedArray()) }
}

/** The usual price of each card on a day. */
internal fun Client.day(
    day: String,
    vararg amounts: Pair<String, Long?>,
    source: String = "cardmarket",
    currency: String = "EUR",
) = prices(
    day,
    *amounts
        .map { (card, amount) ->
            price(card, amount)
        }.toTypedArray(),
    source = source,
    currency = currency,
)

/** The same amount for all of them. */
internal fun Client.day(
    day: String,
    cards: List<String>,
    amount: Long = 100,
) = day(day, *cards.map { it to amount }.toTypedArray())

/** A page below `/backoffice/prices`, when all that was delivered is worked out. */
internal fun Browser.prices(
    server: Server,
    address: String = "",
): Page {
    server.settled()
    return get("/backoffice/prices$address").also { assertThat(it.status).describedAs(address).isEqualTo(200) }
}

/** What is drawn with this class, in the order of the page. The short lines of a legend aren't among them. */
internal fun Page.paths(style: String): List<String> =
    Regex("<path class=\"$style\" d=\"([^\"]*)\"")
        .findAll(html)
        .map {
            it.groupValues[1]
        }.filterNot { it == "M1 5H27" }
        .toList()

internal fun String.times(of: Char) = count { it == of }
