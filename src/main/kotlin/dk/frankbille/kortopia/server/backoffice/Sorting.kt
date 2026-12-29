package dk.frankbille.kortopia.server.backoffice

/** What is counted for a set, and added up for a series or a language. */
data class Counts(
    val sets: Long = 0,
    /** Without those that are removed. */
    val cards: Long = 0,
    val pictures: Long = 0,
    val prices: Long = 0,
    /** Those that have no price now, and had one before. */
    val lost: Long = 0,
    /** The printed sizes of the sets that can be compared, and how many of those numbers there is a card for. */
    val printed: Long = 0,
    val found: Long = 0,
) {
    val withoutPicture get() = cards - pictures
    val withoutPrice get() = cards - prices

    operator fun plus(other: Counts) = Counts(
        sets + other.sets, cards + other.cards, pictures + other.pictures, prices + other.prices, lost + other.lost, printed + other.printed, found + other.found,
    )
}

fun Iterable<Counts>.sum() = fold(Counts(), Counts::plus)

/** A line in a table of languages, series or sets. [released] is as it was delivered, `2030-06-14`, and for several sets that of the newest. */
data class Group(val name: String, val address: String, val note: String?, val released: String?, val counts: Counts)

/** The order of such a table: `released` in the address, or `-released` for the other way around. */
class Sorting(asked: String?, default: String, private val address: (String) -> String) {
    enum class By(val title: String, val isNumber: Boolean, val beginsHigh: Boolean) {
        NAME("Name", false, false), RELEASED("Released", true, true), CARDS("Cards", true, true),
        // The least complete is what one looks for.
        PRINTED("Of the printed", true, false), PICTURES("With a picture", true, false), PRICES("With a price", true, false),
    }

    data class Column(val title: String, val address: String, val isNumber: Boolean, val order: String?)

    val key: String = asked?.takeIf { by(it) != null } ?: default
    private val by = by(key)!!
    private val isHigh = key.startsWith("-")

    val columns: List<Column> = By.entries.map { column ->
        val here = column == by
        val high = if (here) !isHigh else column.beginsHigh
        Column(column.title, address((if (high) "-" else "") + column.name.lowercase()), column.isNumber, if (!here) null else if (isHigh) "descending" else "ascending")
    }

    /** What has nothing to compare comes last either way, and what is equal has the newest first. */
    fun <T> sorted(all: List<T>, group: (T) -> Group): List<T> {
        fun <V : Comparable<V>> order(value: (Group) -> V?): Comparator<T> =
            compareBy(if (isHigh) nullsLast(reverseOrder<V>()) else nullsLast(naturalOrder<V>())) { value(group(it)) }
        val first = when (by) {
            By.NAME -> order { it.name.lowercase() }
            By.RELEASED -> order { it.released }
            By.CARDS -> order { it.counts.cards }
            By.PRINTED -> order { share(it.counts.found, it.counts.printed) }
            By.PICTURES -> order { share(it.counts.pictures, it.counts.cards) }
            By.PRICES -> order { share(it.counts.prices, it.counts.cards) }
        }
        return all.sortedWith(first.then(compareBy(nullsLast(reverseOrder<String>())) { group(it).released }).thenBy { group(it).name })
    }

    private fun share(part: Long, whole: Long): Double? = if (whole <= 0) null else part.toDouble() / whole

    private companion object {
        fun by(key: String): By? = By.entries.firstOrNull { it.name.lowercase() == key.removePrefix("-") }
    }
}
