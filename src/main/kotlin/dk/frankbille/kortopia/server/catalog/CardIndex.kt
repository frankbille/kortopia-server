package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.feed.FeedService
import dk.frankbille.kortopia.server.feed.FeedName
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.text.Normalizer
import java.util.Locale
import kotlin.concurrent.thread

private val ACCENTS = Regex("[\\u0300-\\u036f]")
private val BLANKS = Regex("[\\s\\p{Z}\\p{Cc}]+")
private val ZEROS = Regex("(?<![0-9])0+(?=[0-9])")

/** Text as it is compared: `Pébblit` is `pebblit`, and wide or narrow characters are the ordinary ones. A Japanese か and が stay two. */
fun plain(text: String): String {
    val bare = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(ACCENTS, "")
    return Normalizer.normalize(bare, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(BLANKS, " ").trim()
}

/** `004/102` and `4/102` are the same number. */
private fun withoutZeros(text: String) = text.replace(ZEROS, "")

private fun forLike(text: String) = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

/** A row of `card_index`. */
data class Indexed(val names: String, val keys: String, val number: Int?)

/** What was typed, made ready to look for in `card_index`. */
class Wanted(typed: String) {
    private val all = plain(typed.take(100))

    /** More words than this say nothing more. */
    private val words = all.split(' ').filter { it.isNotEmpty() }.take(8)
    val isEmpty get() = words.isEmpty()

    /**
     * Every word must be there: anywhere in a name, as a whole number, or as the beginning of an id with or without its language.
     * For `card_index` as `i`, with [arguments].
     */
    val condition = words.joinToString(" AND ") { "(i.names LIKE ? ESCAPE '\\' OR i.keys LIKE ? ESCAPE '\\' OR i.keys LIKE ? ESCAPE '\\')" }
    val arguments: List<Any> = words.flatMap { listOf("%${forLike(it)}%", "% ${forLike(withoutZeros(it))} %", "%\n${forLike(it)}%") }

    /** For `i.names`: a card that is called exactly this. */
    val exactly = "%\n${forLike(all)}\n%"

    fun isIn(vararg texts: String?) = !isEmpty && texts.any { it != null && all in plain(it) }
}

/**
 * `card_index` has what is inside a card's JSON and the database has to look for or count. The database can read JSON, but it takes too
 * long for all cards, and it doesn't find `Pébblit` for `pebblit`.
 *
 * It can't stay wrong: it is written in the same transaction as the card, and all of it is compared with the cards each time the server starts. So it is also right
 * after an older version has been running, after a restore, and when [index] is changed. Nothing the app gets comes from here.
 */
@Component
class CardIndex(private val db: Database, private val feeds: FeedService, private val json: ObjectMapper) {
    @Volatile
    private var checked = false

    /** Before that, some cards may not be found. It takes a moment after the start. */
    val isReady get() = checked

    fun index(id: String, body: String): Indexed {
        val card = json.readTree(body)
        fun text(field: String) = plain(card.get(field)?.asString().orEmpty())
        val names = listOf(text("name")) + card.get("names")?.values().orEmpty().map { plain(it.asString()) }
        val number = text("number")
        val numbers = "$number ${text("printed")}".split(' ').filter { it.isNotEmpty() }.map(::withoutZeros).distinct()
        val plainId = plain(id)
        return Indexed(
            names.filter { it.isNotEmpty() }.distinct().joinToString("\n", "\n", "\n"),
            numbers.joinToString(" ", " ", " ") + "\n$plainId\n${plainId.substringAfter('/')}",
            number.takeIf { it.isNotEmpty() && it.all { digit -> digit in '0'..'9' } }?.toIntOrNull(),
        )
    }

    /** [cards] is the body by id. In the transaction that writes them. */
    fun write(cards: Map<String, String>) = save(cards.mapValues { (id, body) -> index(id, body) })

    private fun save(rows: Map<String, Indexed>) {
        db.jdbc.batchUpdate(
            "INSERT INTO card_index (card_id, names, keys, number) VALUES (?, ?, ?, CAST(? AS INTEGER)) " +
                "ON CONFLICT (card_id) DO UPDATE SET names = excluded.names, keys = excluded.keys, number = excluded.number",
            rows.map { (id, row) -> arrayOf<Any?>(id, row.names, row.keys, row.number?.toString()) },
        )
    }

    @EventListener(ApplicationReadyEvent::class)
    fun begin() {
        thread(name = "card-index", isDaemon = true) { check() }
    }

    /** Corrects what differs from the cards, and says how many that were. Reading holds nobody up. */
    fun check(): Int = try {
        var corrected = 0
        var after = ""
        while (true) {
            val (last, wrong) = wrong("c.id > ? ORDER BY c.id LIMIT 2000", after)
            if (wrong.isNotEmpty()) {
                // Once more, now that nobody else can write cards.
                corrected += feeds.write(FeedName.CARDS) { wrong("c.id ${db.among}", db.list(wrong.keys)).second.also(::save).size }
            }
            after = last ?: break
        }
        checked = true
        if (corrected > 0) log.info("Made the index of {} cards", corrected)
        corrected
    } catch (e: Exception) {
        log.error("The index of the cards couldn't be checked", e) // tried again by Housekeeping
        0
    }

    /** The last id that was looked at, and what the rows that are wrong or missing should be. */
    private fun wrong(where: String, argument: String): Pair<String?, Map<String, Indexed>> {
        var last: String? = null
        val wrong = LinkedHashMap<String, Indexed>()
        db.jdbc.query("SELECT c.id, c.body, i.names, i.keys, i.number FROM card c LEFT JOIN card_index i ON i.card_id = c.id WHERE $where", { rs ->
            val id = rs.getString(1)
            val names: String? = rs.getString(3)
            val there = names?.let { Indexed(it, rs.getString(4), rs.getInt(5).takeUnless { rs.wasNull() }) }
            val right = index(id, rs.getString(2))
            if (there != right) wrong[id] = right
            last = id
        }, argument)
        return last to wrong
    }

    private companion object {
        val log = LoggerFactory.getLogger(CardIndex::class.java)!!
    }
}
