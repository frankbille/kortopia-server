package dk.frankbille.kortopia.server.portfolio.value

/** Copies that are the same to the price: how many more or fewer there are from a day on. */
class Holding(
    val share: Int,
) {

    val changes = HashMap<Long, Int>()

    fun add(
        count: Int,
        day: Long,
    ) {
        changes.merge(day, count, Int::plus)
    }

    /** One copy more for as long as this. */
    fun add(period: CopyPeriod) {
        add(1, period.from)
        if (period.until != Long.MAX_VALUE) {
            add(-1, period.until)
        }
    }
}

/** How many there are of all of these at the end of each day. The first place is for [before] and everything earlier. */
fun countPerDay(
    holdings: Iterable<Holding>,
    before: Long,
    size: Int,
): IntArray {
    val counts = IntArray(size)
    for (holding in holdings) {
        for ((day, count) in holding.changes) {
            val place = maxOf(0, day - before)
            if (place < size) {
                counts[place.toInt()] += count
            }
        }
    }
    for (place in 1 until size) {
        counts[place] += counts[place - 1]
    }
    return counts
}
