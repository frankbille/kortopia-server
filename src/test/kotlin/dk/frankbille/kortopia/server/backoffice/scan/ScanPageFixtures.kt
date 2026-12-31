package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.replays
import dk.frankbille.kortopia.server.fixture.scans
import dk.frankbille.kortopia.server.fixture.sentScan
import dk.frankbille.kortopia.server.fixture.taken
import java.net.URLEncoder

// Everything here is made up.

private const val MOST_AT_ONCE = 100

/** Somebody who collects, with a phone. */
internal fun Server.collector() = signedIn("quillfeather")

internal fun Client.send(vararg scans: Map<String, Any?>) {
    scans.asList().chunked(MOST_AT_ONCE).forEach { scans(*it.toTypedArray()).taken() }
}

internal fun Client.sendReplays(vararg replays: Map<String, Any?>) {
    replays.asList().chunked(MOST_AT_ONCE).forEach { replays(*it.toTypedArray()).taken() }
}

/** So many different cards, none of which looks like another. */
internal fun Server.deliverPebblits(count: Int): List<String> {
    val ids = (101..<101 + count).map { "en/moss1-$it" }
    sync().cards(*ids.map { card(it, more = arrayOf("printed" to "${it.substringAfter('-')}/200")) }.toTypedArray())
    return ids
}

/** A scan where the card that was answered was added, so it was right. */
internal fun confirmedScan(
    number: Int,
    card: String,
    vararg more: Pair<String, Any?>,
) = sentScan(number, "card" to card, "truth" to "confirmed", "rightCard" to card, *more)

/** [count] right answers, spread over the cards, numbered from [first]. */
internal fun confirmedScans(
    count: Int,
    cards: List<String>,
    first: Int = 1,
    vararg more: Pair<String, Any?>,
) = (0..<count).map { confirmedScan(first + it, cards[it % cards.size], *more) }.toTypedArray()

/** The lines of the tables, without their headings. */
internal val Page.lines get() = rows.drop(1)

internal fun encoded(text: String): String = URLEncoder.encode(text, Charsets.UTF_8)
