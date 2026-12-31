package dk.frankbille.kortopia.contract.world

import java.time.Duration

/**
 * Invented results of scans of the cards in [MossHollow], as a phone sends them. A scan is named by a number, which
 * gives the same id every time.
 */
object Scans {

    const val PEBBLIT = "en/moss1-001"
    const val FERNLING = "en/moss1-002"

    fun id(number: Int): String =
        "00000000-0000-7000-8000-%012d".format(number)

    /** When a phone made a scan that is so many days old. */
    fun daysAgo(days: Long): Long =
        System.currentTimeMillis() - Duration.ofDays(days).toMillis()

    /** The scanner answered Pebblit, and the card was added from it. */
    fun scan(
        number: Int,
        at: Long = daysAgo(2),
    ): Map<String, Any> =
        mapOf(
            "id" to id(number),
            "revision" to 1,
            "at" to at,
            "app" to "1.0 (12)",
            "system" to "26.5.1",
            "device" to "iPhone18,1",
            "data" to "vision2-crop1/42600",
            "answer" to "card",
            "card" to PEBBLIT,
            "rule" to "artwork",
            "frames" to 3,
            "considered" to listOf(considered(PEBBLIT, 0.92), considered(FERNLING, 0.61)),
            "numbers" to listOf("1/98"),
            "truth" to "confirmed",
            "rightCard" to PEBBLIT,
        )

    /** The scanner asked which of two cards it was, and nobody has said. */
    fun asked(
        number: Int,
        at: Long = daysAgo(2),
    ): Map<String, Any> =
        scan(number, at) - setOf("card", "rule", "frames", "rightCard") +
            mapOf("answer" to "asked", "cards" to listOf(PEBBLIT, FERNLING), "truth" to "unknown")

    /** What a later version of the scanner answers for the saved picture of a scan. */
    fun replay(number: Int): Map<String, Any> =
        mapOf(
            "scan" to id(number),
            "app" to "1.1 (20)",
            "system" to "26.6",
            "data" to "vision2-crop1/43000",
            "answer" to "gave-up",
        )

    fun scans(
        vararg scans: Any,
        collection: Long = 1,
    ): Map<String, Any> =
        mapOf("collection" to collection, "scans" to scans.toList())

    fun replays(
        vararg replays: Any,
        collection: Long = 1,
    ): Map<String, Any> =
        mapOf("collection" to collection, "replays" to replays.toList())

    private fun considered(
        card: String,
        similarity: Double,
    ): Map<String, Any> =
        mapOf("card" to card, "similarity" to similarity)
}
