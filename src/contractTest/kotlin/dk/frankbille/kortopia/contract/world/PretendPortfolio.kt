package dk.frankbille.kortopia.contract.world

/** What a phone sends about an invented portfolio. All ids and times are the same each time. */
object PretendPortfolio {

    /** On [MossHollow.FIRST_DAY] at noon. */
    const val NOON_OF_THE_FIRST_DAY = 1_718_013_600_000L
    private const val DAY = 86_400_000L

    /** The app's own copy of what identifies [MossHollow.pebblit]. */
    val pebblit = mapOf(
        "id" to "en/moss1-001",
        "name" to "Pébblit",
        "number" to "001/098",
        "setID" to "moss1",
        "setName" to "Moss Hollow",
        "image" to "https://pictures.example.org/moss1/001",
        "versions" to listOf("normal", "reverse", "holo-cosmos"),
    )

    val fernling = mapOf(
        "id" to "en/moss1-002",
        "name" to "Fernling \"the second\" \u2028 🌿",
        "number" to "002",
        "setID" to "moss1",
        "setName" to "Moss Hollow",
        "versions" to emptyList<String>(),
    )

    /** A UUID that nobody takes for a random one. */
    fun id(number: Int): String =
        "00000000-0000-1000-8000-%012d".format(number)

    /** Noon, this many days after the first day with prices. */
    fun noon(daysAfterTheFirst: Int): Long =
        NOON_OF_THE_FIRST_DAY + daysAfterTheFirst * DAY

    fun add(
        change: Int,
        copy: Int,
        card: Map<String, Any> = pebblit,
        version: String = "normal",
        condition: String? = null,
        at: Long = NOON_OF_THE_FIRST_DAY,
    ): Map<String, Any> =
        buildMap {
            put("id", id(change))
            put("type", "add")
            put("copy", id(copy))
            put("card", card)
            put("version", version)
            condition?.let { put("condition", it) }
            put("at", at)
        }

    fun change(
        change: Int,
        copy: Int,
        version: String? = null,
        condition: String? = null,
        at: Long? = null,
    ): Map<String, Any> =
        buildMap {
            put("id", id(change))
            put("type", "change")
            put("copy", id(copy))
            version?.let { put("version", it) }
            condition?.let { put("condition", it) }
            at?.let { put("at", it) }
        }

    fun remove(
        change: Int,
        copy: Int,
        at: Long,
    ): Map<String, Any> =
        mapOf("id" to id(change), "type" to "remove", "copy" to id(copy), "at" to at)

    fun restore(
        change: Int,
        copy: Int,
    ): Map<String, Any> =
        mapOf("id" to id(change), "type" to "restore", "copy" to id(copy))

    /** Copies that were added, changed, removed and brought back, in one request. */
    val everythingThatCanHappen = listOf(
        add(change = 1, copy = 101),
        add(change = 2, copy = 102, version = "reverse", condition = "near-mint", at = noon(-3)),
        add(change = 3, copy = 103, card = fernling, at = noon(1)),
        add(change = 4, copy = 104, at = noon(0)),
        add(change = 5, copy = 105, version = "holo-cosmos", at = noon(2)),
        change(change = 6, copy = 101, condition = "played", at = noon(1)),
        change(change = 7, copy = 102, version = "normal", at = noon(3)),
        remove(change = 8, copy = 104, at = noon(2)),
        remove(change = 9, copy = 105, at = noon(3)),
        restore(change = 10, copy = 105),
    )

    /** Two copies of an entry whose id has letters, which a phone can write in either case. */
    fun importWithLetters(entryId: String): Map<String, Any> =
        mapOf(
            "entries" to listOf(
                mapOf(
                    "id" to entryId,
                    "card" to fernling,
                    "version" to "normal",
                    "quantity" to 2,
                    "addedAt" to noon(-1),
                ),
            ),
        )

    const val ID_IN_CAPITALS = "ABCDEF00-0000-1000-8000-00000000000B"

    /** As the app saved its portfolio before there was a server. */
    val import = mapOf(
        "entries" to listOf(
            mapOf(
                "id" to id(900),
                "card" to pebblit,
                "version" to "normal",
                "quantity" to 3,
                "addedAt" to noon(-1),
            ),
        ),
    )
}
