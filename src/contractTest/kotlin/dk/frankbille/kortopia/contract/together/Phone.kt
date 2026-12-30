package dk.frankbille.kortopia.contract.together

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.world.Fingerprints
import tools.jackson.databind.JsonNode
import java.util.TreeMap

/**
 * Keeps what the server sends, as the contract tells an app to do it.
 *
 * @param limit so few at a time that things change between two pages
 */
class Phone(
    val client: Client,
    private val limit: Int = 500,
) {

    private val sets = TreeMap<String, String>()
    private val cards = TreeMap<String, String>()
    private val prices = TreeMap<String, String>()
    private val copies = TreeMap<String, String>()
    private val values = TreeMap<String, String>()
    private val fingerprints = TreeMap<String, String>()
    private val cursors = mutableMapOf<String, String>()

    fun syncAll() {
        syncCards()
        syncPrices()
        syncPortfolio()
        syncValues()
        syncFingerprints()
    }

    fun syncCards() {
        everyPage("/changes/cards") { page ->
            page.get("sets").values().forEach { sets[it.get("id").asString()] = it.toString() }
            page.get("cards").values().forEach { cards[it.get("id").asString()] = it.toString() }
            page.get("removedSets").values().forEach { sets.remove(it.asString()) }
            page.get("removedCards").values().forEach { cards.remove(it.asString()) }
        }
    }

    fun syncPrices() {
        everyPage("/changes/prices") { page ->
            for (price in page.get("prices").values()) {
                val amounts = listOf("market", "low").map { price.get(it)?.asInt() }
                val name = listOf("card", "version", "source", "currency").joinToString { price.get(it).asString() }
                // Not the day: it doesn't come when nothing but that is new.
                prices[name] = amounts.toString()
            }
        }
    }

    fun syncPortfolio(changes: List<Map<String, Any>> = emptyList()) {
        var unsent = changes
        do {
            val request = buildMap {
                put("changes", unsent)
                put("limit", limit)
                cursors["portfolio"]?.let { put("cursor", it) }
            }
            val page = client.post("/portfolio/sync", request).expect(200).json
            check(page.get("refused").isEmpty) { "$page" }
            unsent = emptyList()
            page.get("copies").values().forEach { copies[it.get("id").asString()] = it.toString() }
            page.get("removed").values().forEach { copies.remove(it.asString()) }
            cursors["portfolio"] = page.get("cursor").asString()
        } while (page.get("more").asBoolean())
    }

    fun syncValues() {
        everyPage("/portfolio/values") { page ->
            for (day in page.get("days").values()) {
                values[listOf("source", "currency", "day").joinToString { day.get(it).asString() }] = day.toString()
            }
        }
    }

    fun syncFingerprints() {
        everyPage(Fingerprints.CHANGES) { page ->
            for (card in page.get("cards").values()) {
                val id = card.get("card").asString()
                if (card.get("fingerprints").isEmpty) {
                    fingerprints.remove(id)
                } else {
                    fingerprints[id] = card.get("fingerprints").toString()
                }
            }
        }
    }

    /** Everything the phone has, by what it is. */
    fun contents(): Map<String, Map<String, String>> =
        mapOf(
            "sets" to sets.toMap(),
            "cards" to cards.toMap(),
            "prices" to prices.toMap(),
            "copies" to copies.toMap(),
            "values" to values.toMap(),
            "fingerprints" to fingerprints.toMap(),
        )

    private fun everyPage(
        path: String,
        save: (JsonNode) -> Unit,
    ) {
        val separator = if ('?' in path) "&" else "?"
        do {
            val cursor = cursors[path]?.let { "&cursor=$it" }.orEmpty()
            val answer: Answer = client.get("$path${separator}limit=$limit$cursor").expect(200)
            save(answer.json)
            cursors[path] = answer.text("cursor")
        } while (answer.json.get("more").asBoolean())
    }
}
