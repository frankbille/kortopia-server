package dk.frankbille.kortopia.server.fingerprint

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.fixture.METHOD
import org.assertj.core.api.Assertions.assertThat

/** What a phone has after reading all there is, and everything it was sent along the way. */
class FingerprintPhone(
    private val user: Client,
    private val query: String = "",
    var cursor: String = "",
) {

    /** For each card its fingerprints, as base64. */
    val cards = HashMap<String, List<String>>()
    val received = ArrayList<String>()

    fun fetch(
        limit: Int = 500,
        betweenPages: (Int) -> Unit = {},
    ): FingerprintPhone {
        var page = 0
        do {
            val after = if (cursor.isEmpty()) "" else "&cursor=$cursor"
            val answer = user.get("/changes/fingerprints?method=$METHOD&limit=$limit$query$after")
            assertThat(answer.status).describedAs(answer.text).isEqualTo(200)
            val json = answer.json
            assertThat(json.get("cards").size()).isLessThanOrEqualTo(limit)
            for (card in json.get("cards").values()) {
                val id = card.get("card").asString()
                val fingerprints = card.get("fingerprints").values().map { it.asString() }
                received.add(id)
                if (fingerprints.isEmpty()) cards.remove(id) else cards[id] = fingerprints
            }
            cursor = json.get("cursor").asString()
            betweenPages(++page)
        } while (json.get("more").asBoolean())
        return this
    }
}
