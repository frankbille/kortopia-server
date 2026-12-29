package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.db.Database

/** What a card can lack. */
enum class Lack(val what: String) {
    PICTURES("picture"), PRICES("price");

    fun has(counts: CardCounts) = if (this == PICTURES) counts.pictures else counts.prices
    fun lacks(counts: CardCounts) = counts.cards - has(counts)

    /** Those that had it before. A picture is never taken away again. */
    fun lost(counts: CardCounts) = if (this == PICTURES) 0 else counts.lost
}

/** Which of the cards that lack something. The names are in the address. */
enum class Show(val key: String?) {
    /** Those one wouldn't expect: other cards in the set have it, or the card itself had it before. */
    STANDS_OUT(null),

    /** Sets where no card has it. */
    WHOLE_SETS("sets"), ALL("all"),
}

/**
 * How much is missing in one language, divided into what stands out and what is known.
 *
 * What is missing in a whole set, or a whole language, was never there to get. Then it says so once, instead of a line for each card, which would hide the one
 * card that is missing in a set where all others are there. Nothing here knows any language or source: it follows from what the server has at the moment, so a
 * language that gets its first prices moves by itself.
 */
data class Gap(val language: String, val standsOut: Long, val wholeSets: Long, val inWholeSets: Long, val all: Long, val nowhere: Boolean)

fun gap(language: String, lack: Lack, sets: List<SetCounts>): Gap {
    val counts = sets.map { it.counts }.filter { it.cards > 0 }
    val whole = counts.filter { lack.has(it) == 0L }
    val all = counts.sumOf(lack::lacks)
    val inWhole = whole.sumOf { lack.lacks(it) - lack.lost(it) }
    return Gap(language, all - inWhole, whole.size.toLong(), inWhole, all, whole.size == counts.size && whole.all { lack.lost(it) == 0L })
}

/** For `card` as `c`, and what `Catalog` knows of its prices as `p`. */
fun lacking(db: Database, lack: Lack, show: Show, sets: List<SetCounts>): Condition {
    val some = db.list(sets.filter { lack.has(it.counts) > 0 && lack.lacks(it.counts) > 0 }.map { it.set.id })
    return when {
        show == Show.WHOLE_SETS -> throw IllegalArgumentException("Those are sets")
        lack == Lack.PICTURES && show == Show.ALL -> Condition("c.removed = FALSE AND ${Catalog.NO_PICTURE}")
        lack == Lack.PICTURES -> Condition("c.removed = FALSE AND ${Catalog.NO_PICTURE} AND c.set_id ${db.among}", some)
        show == Show.ALL -> Condition("c.removed = FALSE AND COALESCE(p.has, 0) = 0")
        else -> Condition("c.removed = FALSE AND (p.has = 0 OR (p.has IS NULL AND c.set_id ${db.among}))", some)
    }
}

fun Condition.inLanguage(language: String?) = if (language == null) this else Condition("$sql AND c.language = ?", *arguments, language)
