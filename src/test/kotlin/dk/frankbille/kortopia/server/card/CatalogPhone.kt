package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.fixture.ids
import org.assertj.core.api.Assertions.assertThat

/** What a phone has after reading all there is, and everything it was sent along the way. */
class CatalogPhone(
    private val user: Client,
    private val query: String = "",
) {

    var cursor = ""
    val sets = HashSet<String>()
    val cards = HashMap<String, String>()
    val received = ArrayList<String>()

    fun fetch(
        limit: Int,
        betweenPages: (Int) -> Unit = {},
    ): CatalogPhone {
        var page = 0
        do {
            val answer =
                user.get(
                    "/changes/cards?limit=$limit$query${if (cursor.isEmpty()) "" else "&cursor=$cursor"}",
                )
            assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
            val json = answer.json
            val count = listOf("sets", "cards", "removedSets", "removedCards").sumOf { json.get(it).size() }
            assertThat(count).isLessThanOrEqualTo(limit)
            sets.addAll(json.ids("sets"))
            json.get("cards").values().forEach { cards[it.get("id").asString()] = it.get("name").asString() }
            sets.removeAll(json.ids("removedSets").toSet())
            json.ids("removedCards").forEach(cards::remove)
            for (field in listOf("sets", "cards", "removedSets", "removedCards")) received.addAll(json.ids(field))
            cursor = json.get("cursor").asString()
            betweenPages(++page)
        } while (json.get("more").asBoolean())
        return this
    }
}
