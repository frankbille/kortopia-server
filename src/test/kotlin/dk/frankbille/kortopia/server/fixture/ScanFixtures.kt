package dk.frankbille.kortopia.server.fixture

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.TestClock
import org.assertj.core.api.Assertions.assertThat
import java.time.Duration

// Everything here is made up.

const val PEBBLIT = "en/moss1-001"
const val OTHER_PEBBLIT = "en/moss1-002"
const val MOSSKIT = "en/moss1-003"

fun scanId(number: Int): String = "00000000-0000-4000-8000-%012d".format(number)

/** The cards that the scans are of. */
fun Server.deliverScannedCards() {
    val sync = sync()
    sync.sets(set("en/moss1"))
    sync.cards(
        card(PEBBLIT, more = arrayOf("printed" to "001/050")),
        card(OTHER_PEBBLIT, more = arrayOf("printed" to "002/050")),
        card(MOSSKIT, more = arrayOf("name" to "Mosskit", "printed" to "003/050")),
    )
}

/** A scan answered with [PEBBLIT], about which nothing is said yet. A field given as null is left out. */
fun sentScan(
    number: Int = 1,
    vararg more: Pair<String, Any?>,
): Map<String, Any?> =
    mapOf(
        "id" to scanId(number),
        "revision" to 1,
        "at" to TestClock.START.toEpochMilli(),
        "app" to "1.4 (27)",
        "system" to "26.2",
        "device" to "iPhone18,1",
        "data" to "vision2-crop1/1000",
        "answer" to "card",
        "card" to PEBBLIT,
        "rule" to "number",
        "truth" to "unknown",
        *more,
    ).filterValues { it != null }

/** What makes a scan one that asked, or gave up. */
fun asked(vararg cards: String) =
    arrayOf("answer" to "asked", "card" to null, "rule" to null, "cards" to cards.toList())

fun gaveUp() = arrayOf<Pair<String, Any?>>("answer" to "gave-up", "card" to null, "rule" to null)

fun sentReplay(
    number: Int = 1,
    vararg more: Pair<String, Any?>,
): Map<String, Any?> =
    mapOf(
        "scan" to scanId(number),
        "app" to "2.0 (31)",
        "system" to "26.2",
        "data" to "vision2-crop1/1200",
        "answer" to "card",
        "card" to PEBBLIT,
        "rule" to "number",
        *more,
    ).filterValues { it != null }

fun considered(vararg cards: Pair<String, Double>) = cards.map { mapOf("card" to it.first, "similarity" to it.second) }

fun Client.scans(
    vararg scans: Any?,
    collection: Long = 1,
    wrong: Boolean = false,
) = post("/me/scans", mapOf("collection" to collection, "scans" to scans.toList()), wrong)

fun Client.replays(
    vararg replays: Any?,
    collection: Long = 1,
    wrong: Boolean = false,
) = post("/me/scans/replays", mapOf("collection" to collection, "replays" to replays.toList()), wrong)

/** Everything was taken. */
fun Answer.taken(): Answer =
    also {
        assertThat(status).describedAs(text).isEqualTo(200)
        assertThat(get("refused").size()).describedAs(text).isZero()
    }

/** The id and code of each one that was refused. */
fun Answer.refusedScans(): List<Pair<String, String>> {
    assertThat(status).describedAs(text).isEqualTo(200)
    return get("refused").values().map { it.get("id").asString() to it.get("code").asString() }
}

fun Server.scanRows(): List<Map<String, Any?>> = jdbcTemplate.queryForList("SELECT * FROM scan ORDER BY user_id, id")

fun Server.scanRow(number: Int = 1): Map<String, Any?> =
    jdbcTemplate.queryForMap("SELECT * FROM scan WHERE id = ?", scanId(number))

fun Server.replayRows(): List<Map<String, Any?>> =
    jdbcTemplate.queryForList("SELECT * FROM scan_replay ORDER BY user_id, scan_id, app, data")

fun Server.countRows(table: String): Long =
    jdbcTemplate.queryForObject("SELECT COUNT(*) FROM $table", Long::class.java)!!

/** For what is done after the answer. */
fun eventually(check: () -> Unit) {
    val until = System.nanoTime() + Duration.ofSeconds(10).toNanos()
    while (true) {
        try {
            return check()
        } catch (error: AssertionError) {
            if (System.nanoTime() > until) throw error
            Thread.sleep(20)
        }
    }
}
