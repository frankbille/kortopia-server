package dk.frankbille.kortopia.server.portfolio.value

/**
 * The days that are worked out. Place 0 is the day before the first of them, which they are compared with.
 *
 * @param copies all copies on each day
 */
class DayWindow(
    val before: Long,
    val copies: IntArray,
) {

    val size = copies.size

    /**
     * The days of one source until [lastDay]. They begin when a copy first had a price, and one that has been given out
     * stays, whatever became of it.
     *
     * @param knownDay the first day that has been given out
     * @param graded how many copies count with a graded price. They are not in [sum]
     */
    fun findDays(
        origin: PriceOrigin,
        lastDay: Long,
        sum: OriginSums?,
        knownDay: Long?,
        graded: IntArray? = null,
    ): List<WindowDay> {
        val firstPriced =
            (1 until size)
                .firstOrNull { (sum != null && sum.priced[it] > 0) || (graded != null && graded[it] > 0) }
                ?.let { before + it }
        val begin = listOfNotNull(knownDay, firstPriced).minOrNull() ?: return emptyList()
        val numbers = sum ?: OriginSums(size)
        return (maxOf(begin, before + 1)..lastDay).map { day ->
            val place = (day - before).toInt()
            val fromPrices = numbers.fromPrices[place].takeIf { day > begin }
            val gradedCopies = graded?.get(place) ?: 0
            WindowDay(
                place = place,
                isFirst = day == begin,
                day =
                    ValueDay(
                        source = origin.source,
                        currency = origin.currency,
                        day = day.toInt(),
                        value = numbers.value[place],
                        copies = copies[place],
                        unpriced = copies[place] - numbers.priced[place] - gradedCopies,
                        olderPrice = numbers.older[place],
                        fromPrices = fromPrices,
                        fromCards = fromPrices?.let { numbers.value[place] - numbers.value[place - 1] - it },
                    ),
            )
        }
    }
}
