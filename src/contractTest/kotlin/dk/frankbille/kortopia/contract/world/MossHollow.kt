package dk.frankbille.kortopia.contract.world

import dk.frankbille.kortopia.contract.http.Client

/**
 * Invented sets, cards and prices, with every field that can be delivered. They are the same each time, on days that
 * have long passed.
 */
object MossHollow {

    /** With everything a set can have. */
    val set = mapOf(
        "id" to "en/moss1",
        "language" to "en",
        "name" to "Moss Hollow",
        "names" to mapOf("ja" to "こけの谷", "da" to "Mosdalen"),
        "series" to "Hollow",
        "code" to "MHO",
        "releaseDate" to "2024-03-01",
        "official" to 98,
    )

    /** With only what a set must have. */
    val bareSet = mapOf(
        "id" to "en/fern1",
        "name" to "Fern \"Gully\" & Sons",
    )

    val japaneseSet = mapOf(
        "id" to "ja/koke1",
        "name" to "こけの谷",
        "releaseDate" to "2023-11-10",
    )

    val sets = listOf(set, bareSet, japaneseSet)

    /** With everything a card can have, and fields inside `extra` in another order than they are saved in. */
    val pebblit = mapOf(
        "id" to "en/moss1-001",
        "set" to "en/moss1",
        "name" to "Pébblit",
        "names" to mapOf("ja" to "ペブリット", "da" to "Stenvæsen"),
        "number" to "001",
        "printed" to "1/98",
        "position" to 1,
        "versions" to listOf("normal", "reverse", "holo-cosmos"),
        "illustrator" to "Ida \"Lyng\" O'Moss",
        "rarity" to "Common",
        "category" to "Creature",
        "reprinted" to true,
        "stamped" to true,
        "references" to listOf(
            mapOf("source" to "cardmarket", "id" to "1234", "version" to "normal"),
            mapOf("source" to "tcgdex", "id" to "moss1-001"),
        ),
        "extra" to mapOf(
            "types" to listOf("Moss", "Stone"),
            "hp" to 60,
            "attacks" to listOf(mapOf("name" to "Pebble Toss", "damage" to 10.5, "cost" to listOf("Moss"))),
            "retreat" to null,
            "legal" to mapOf("standard" to true, "expanded" to false),
        ),
    )

    /** With only what a card must have. */
    val fernling = mapOf(
        "id" to "en/moss1-002",
        "set" to "en/moss1",
        "name" to "Fernling",
        "number" to "002",
    )

    /** Its id and name have characters that need care in addresses and in JSON. */
    val oddOne = mapOf(
        "id" to "en/moss1-%3F+é",
        "set" to "en/moss1",
        "name" to "Mossy <\\> \u2028 🌿",
        "number" to "?",
        "position" to 3,
        "versions" to listOf(""),
    )

    val japaneseCard = mapOf(
        "id" to "ja/koke1-001",
        "set" to "ja/koke1",
        "name" to "ペブリット",
        "names" to mapOf("en" to "Pebblit"),
        "number" to "001",
        "versions" to listOf("normal"),
    )

    val cards = listOf(pebblit, fernling, oddOne, japaneseCard)

    /** The address of [oddOne], as the part after `/cards/`. */
    const val ODD_ONE_IN_AN_ADDRESS = "en/moss1-%253F+%C3%A9"

    const val FIRST_DAY = "2024-06-10"
    const val SECOND_DAY = "2024-06-11"

    /** There are no prices for the day between. */
    const val LAST_DAY = "2024-06-13"

    fun price(
        card: String,
        version: String = "normal",
        market: Int? = null,
        low: Int? = null,
    ): Map<String, Any> =
        buildMap {
            put("card", card)
            put("version", version)
            market?.let { put("market", it) }
            low?.let { put("low", it) }
        }

    fun pricesAddress(
        day: String,
        source: String = "cardmarket",
        currency: String = "EUR",
    ): String =
        "/ingest/prices?source=$source&currency=$currency&day=$day"

    /** Each is a change of its own, so the numbers of the changes are the same each time. */
    fun deliverCards(deliverer: Client) {
        deliverer.deliver("/ingest/sets", sets).expect(200)
        deliverer.deliver("/ingest/cards", cards).expect(200)
    }

    /**
     * Three days from one source, and one from another in another currency. One price goes up, one stays, one goes
     * away, and one has only the lowest offer.
     */
    fun deliverPrices(deliverer: Client) {
        deliverer.deliver(
            pricesAddress(FIRST_DAY),
            listOf(
                price("en/moss1-001", market = 125, low = 20),
                price("en/moss1-001", "reverse", market = 310),
                price("en/moss1-002", low = 5),
                price("ja/koke1-001", market = 900, low = 700),
            ),
        ).expect(200)
        deliverer.deliver(
            pricesAddress(SECOND_DAY),
            listOf(
                price("en/moss1-001", market = 150, low = 20),
                price("en/moss1-001", "reverse", market = 310),
                price("en/moss1-002", low = 5),
            ),
        ).expect(200)
        deliverer.deliver(
            pricesAddress(LAST_DAY),
            listOf(
                price("en/moss1-001", market = 145, low = 0),
                price("en/moss1-001", "reverse"),
                price("en/moss1-002", low = 5),
            ),
        ).expect(200)
        deliverer.deliver(
            pricesAddress(SECOND_DAY, "tcgplayer", "USD"),
            listOf(price("en/moss1-001", market = 175, low = 110)),
        ).expect(200)
    }
}
