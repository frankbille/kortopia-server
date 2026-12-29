package dk.frankbille.kortopia.server.portfolio.value

/** The numbers of one source. The first place is the day before the first one that was asked for. Arrays, for speed. */
class OriginSums(
    size: Int,
) {

    val value = LongArray(size)
    val priced = IntArray(size)
    val older = IntArray(size)
    val fromPrices = LongArray(size)

    fun add(
        series: HeldSeries,
        prices: SeriesPrices,
        before: Long,
    ) {
        for (holding in series.holdings) {
            val counts = countPerDay(listOf(holding), before, value.size)
            var yesterday: Int? = null
            for (place in counts.indices) {
                val worth =
                    if (prices.hasPoint(place)) {
                        prices.findWorth(place, holding.share)
                    } else {
                        yesterday // nothing is made up: it is the last price there was
                    }
                if (worth != null) {
                    value[place] += counts[place].toLong() * worth
                    priced[place] += counts[place]
                    if (!prices.hasPoint(place)) {
                        older[place] += counts[place]
                    }
                    // Only what became dearer or cheaper while it was there. Everything else comes from the cards.
                    if (place > 0 && yesterday != null) {
                        fromPrices[place] += minOf(counts[place], counts[place - 1]).toLong() * (worth - yesterday)
                    }
                }
                yesterday = worth
            }
        }
    }
}
