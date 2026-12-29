package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.Settings
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.portfolio.dayOf
import org.springframework.boot.info.BuildProperties
import org.springframework.jdbc.core.queryForObject
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.time.Clock

/** When something of one kind last came. [at] is empty when that isn't known, and [otherwise] says why. */
data class Arrival(val what: String, val at: Long?, val otherwise: String)

/** The newest day of prices from a source, and how many days before today that is. */
data class PriceSource(val source: String, val currency: String, val day: Long, val age: Long) {
    val old get() = age >= OLD

    companion object {
        /** The prices come every day. Yesterday's are the newest until today's have come. */
        const val OLD = 2L
    }
}

/** A number of rows. When there are very many, it is only roughly known: [about], or at least that many. */
data class Rows(val number: Long, val about: Boolean = false, val atLeast: Boolean = false) {
    val text: String get() = if (about) Format.about(number) else if (atLeast) "more than ${Format.number(number)}" else Format.number(number)
}

data class Status(
    val now: Long,
    val problems: List<String>,
    val version: String,
    val arrivals: List<Arrival>,
    val sources: List<PriceSource>,
    val sets: Long,
    val cards: Long,
    /** Cards that have one. */
    val pictures: Long,
    val pictureBytes: Long,
    val prices: Long,
    val history: Rows,
    val users: Long,
    val turnedOff: Long,
    val databaseBytes: Long,
    val freeBytes: Long,
    val diskBytes: Long,
)

private const val EXACT = 200_000L
private const val GIGABYTE = 1_000_000_000L

/** Cards are delivered by hand now and then, so it says nothing that they are old. */
fun problems(cards: Long, prices: Long, sources: List<PriceSource>, free: Long, disk: Long, ofPrices: List<String> = emptyList()): List<String> = buildList {
    if (cards == 0L) add("There are no cards")
    if (cards > 0 && prices == 0L) add("There are no prices")
    for (source in sources.filter { it.old }) add("No new prices from ${source.source} (${source.currency}) for ${source.age} days")
    addAll(ofPrices)
    if (isNearlyFull(free, disk)) add("The disk is nearly full: ${Format.size(free)} is free")
}

/** Under 1 GB, or under a twentieth of it. */
fun isNearlyFull(free: Long, disk: Long): Boolean = free < GIGABYTE || free < disk / 20

/**
 * How all is on the server. Everything is counted by the database, and no page may make it go through the whole history of prices.
 * It only reads, without a transaction.
 */
@Component
class ServerStatus(private val db: Database, private val settings: Settings, private val clock: Clock, private val totals: PriceTotals, build: BuildProperties?) {
    private val jdbc = db.jdbc

    /** A commit is long and its beginning says enough. */
    private val version = (build?.version ?: "dev").let { if (it.matches(Regex("[0-9a-f]{40}"))) it.take(12) else it }

    fun look(): Status {
        val now = clock.millis()
        val today = dayOf(now)
        val sources = jdbc.query("SELECT source, currency, day FROM price_source ORDER BY source, currency") { rs, _ ->
            PriceSource(rs.getString(1), rs.getString(2), rs.getLong(3), today - rs.getLong(3))
        }
        val sets = one("SELECT COUNT(*) FROM card_set WHERE removed = FALSE")
        val cards = one("SELECT COUNT(*) FROM card WHERE removed = FALSE")
        val pictures = one("SELECT COUNT(*) FROM card WHERE removed = FALSE AND (large_image IS NOT NULL OR small_image IS NOT NULL)")
        // Of the files: two sizes for a card, and cards with the same picture share it.
        val pictureBytes = one("SELECT COALESCE(SUM(bytes), 0) FROM (SELECT MAX(bytes) AS bytes FROM card_image GROUP BY sha256) files")
        val prices = one("SELECT COUNT(*) FROM price_series WHERE market IS NOT NULL OR low IS NOT NULL")
        val (free, disk) = disk()
        return Status(
            now, problems(cards, prices, sources, free, disk, totals.problems()), version,
            arrivals(mapOf("sets" to sets, "cards" to cards, "images" to pictures, "prices" to sources.size.toLong())), sources,
            sets, cards, pictures, pictureBytes, prices, history(),
            one("SELECT COUNT(*) FROM app_user"), jdbc.queryForObject<Long>("SELECT COUNT(*) FROM app_user WHERE disabled = ?", true)!!,
            databaseBytes(), free, disk,
        )
    }

    /** How many prices there are for all days. Counts no further than [exact], and guesses the rest from what the database knows already. */
    fun history(exact: Long = EXACT): Rows {
        val counted = jdbc.queryForObject<Long>("SELECT COUNT(*) FROM (SELECT 1 FROM price_point LIMIT ?) counted", exact)!!
        if (counted < exact) return Rows(counted)
        val guess = jdbc.query(
            if (db.isSqlite) {
                "SELECT MAX(rowid) FROM price_point"
            } else {
                // The rows for each page at the last ANALYZE, and how many pages there are now.
                "SELECT CAST(CAST(reltuples AS double precision) / relpages * (pg_relation_size(oid) / CAST(current_setting('block_size') AS integer)) AS bigint) " +
                    "FROM pg_class WHERE oid = CAST('price_point' AS regclass) AND reltuples >= 0 AND relpages > 0"
            },
        ) { rs, _ -> rs.getLong(1) }.firstOrNull()
        return if (guess == null) Rows(exact, atLeast = true) else Rows(maxOf(guess, exact), about = true)
    }

    private fun one(query: String): Long = jdbc.queryForObject<Long>(query)!!

    private fun arrivals(there: Map<String, Long>): List<Arrival> {
        val at = jdbc.query("SELECT kind, at FROM last_delivery") { rs, _ -> rs.getString(1) to rs.getLong(2) }.toMap()
        return listOf("sets" to "Sets", "cards" to "Cards", "images" to "Pictures", "prices" to "Prices").map { (kind, what) ->
            // A database from before this was remembered can have prices and not know when they came.
            Arrival(what, at[kind], if (there.getValue(kind) > 0) "Not recorded yet" else "Never")
        }
    }

    private fun databaseBytes(): Long = if (db.isSqlite) {
        listOf("kortopia.db", "kortopia.db-wal").map(settings.dataDir::resolve).filter(Files::exists).sumOf(Files::size)
    } else {
        one("SELECT pg_database_size(current_database())")
    }

    /** Free and all of the disk where the data dir is, or will be. */
    private fun disk(): Pair<Long, Long> {
        val there = generateSequence(settings.dataDir.toAbsolutePath()) { it.parent }.first(Files::exists)
        val store = Files.getFileStore(there)
        return store.usableSpace to store.totalSpace
    }
}
