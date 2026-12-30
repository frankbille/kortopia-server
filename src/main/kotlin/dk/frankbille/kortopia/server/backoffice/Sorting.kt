package dk.frankbille.kortopia.server.backoffice

/** The order of such a table: `released` in the address, or `-released` for the other way around. */
class Sorting(
    requestedKey: String?,
    defaultKey: String,
    private val buildAddress: (String) -> String,
) {

    val key: String = requestedKey?.takeIf { findSortKey(it) != null } ?: defaultKey
    private val sortKey = findSortKey(key)!!
    private val isHigh = key.startsWith("-")

    val columns: List<SortColumn> = SortKey.entries.map(::buildColumn)

    /** What has nothing to compare comes last either way, and what is equal has the newest first. */
    fun <T> sorted(
        all: List<T>,
        toGroup: (T) -> CardGroup,
    ): List<T> {
        fun <V : Comparable<V>> compareBySortKey(value: (CardGroup) -> V?): Comparator<T> {
            val order = if (isHigh) reverseOrder<V>() else naturalOrder<V>()
            return compareBy(nullsLast(order)) { value(toGroup(it)) }
        }
        val first =
            when (sortKey) {
                SortKey.NAME -> compareBySortKey { it.name.lowercase() }
                SortKey.RELEASED -> compareBySortKey { it.released }
                SortKey.CARDS -> compareBySortKey { it.counts.cards }
                SortKey.PRINTED -> compareBySortKey { findShare(it.counts.found, it.counts.printed) }
                SortKey.PICTURES -> compareBySortKey { findShare(it.counts.pictures, it.counts.cards) }
                SortKey.PRICES -> compareBySortKey { findShare(it.counts.prices, it.counts.cards) }
                SortKey.FINGERPRINTS -> compareBySortKey { findShare(it.counts.fingerprints, it.counts.cards) }
            }
        return all.sortedWith(
            first
                .then(compareBy(nullsLast(reverseOrder<String>())) { toGroup(it).released })
                .thenBy { toGroup(it).name },
        )
    }

    private fun buildColumn(column: SortKey): SortColumn {
        val isSortedBy = column == sortKey
        val beginsHigh = if (isSortedBy) !isHigh else column.beginsHigh
        val direction = if (beginsHigh) "-" else ""
        val order = if (isHigh) "descending" else "ascending"
        return SortColumn(
            title = column.title,
            address = buildAddress(direction + column.name.lowercase()),
            isNumber = column.isNumber,
            order = order.takeIf { isSortedBy },
        )
    }

    private fun findShare(
        part: Long,
        whole: Long,
    ): Double? = if (whole <= 0) null else part.toDouble() / whole

    private companion object {

        fun findSortKey(key: String): SortKey? =
            SortKey.entries.firstOrNull { it.name.lowercase() == key.removePrefix("-") }
    }
}
