package dk.frankbille.kortopia.server.portfolio.value

import org.springframework.stereotype.Service

/** Works out which copies count with a graded price on each day. It only reads. */
@Service
class PortfolioGradedHistoryService(
    private val gradedSeriesRepository: GradedSeriesRepository,
) {

    /** The graded prices there are for what is held. */
    fun findSeries(holdings: Map<GradedKey, Holding>): List<DatedGradedSeries> =
        holdings.keys
            .map { it.cardId }
            .distinct()
            .chunked(CARDS_ASKED_AT_A_TIME)
            .flatMap { gradedSeriesRepository.findSeries(it.toTypedArray()) }
            .filter { it.key in holdings }

    fun addUp(
        series: List<DatedGradedSeries>,
        holdings: Map<GradedKey, Holding>,
        before: Long,
        size: Int,
    ): GradedSums {
        val sums = GradedSums(size)
        // All series of what is held together, as only one of them counts on a day.
        val byKey =
            series
                .sortedWith(compareBy<DatedGradedSeries> { it.source }.thenBy { it.currency })
                .groupBy { it.key }
        for (keys in byKey.keys.chunked(findSeriesAtATime(size))) {
            val prices = findPrices(keys.flatMap { byKey.getValue(it) }, before, size)
            for (key in keys) {
                val counts = countPerDay(listOf(holdings.getValue(key)), before, size)
                addKey(sums, key, byKey.getValue(key), counts, prices)
            }
        }
        return sums
    }

    /** @param series those of [key], the one that goes first at the front */
    private fun addKey(
        sums: GradedSums,
        key: GradedKey,
        series: List<DatedGradedSeries>,
        counts: IntArray,
        prices: Map<Int, SeriesPrices>,
    ) {
        val last = arrayOfNulls<Int>(series.size)
        var yesterday: DatedPrice? = null
        for (place in counts.indices) {
            var today: DatedPrice? = null
            series.forEachIndexed { index, one ->
                val points = prices.getValue(one.id)
                if (points.hasPoint(place)) {
                    last[index] = points.findWorth(place, WHOLE_PRICE)
                }
                val worth = last[index]
                if (today == null && worth != null) {
                    today = DatedPrice(one, worth)
                }
            }
            val found = today
            if (found != null && counts[place] > 0) {
                val part = sums.findPart(PriceOrigin(found.series.source, found.series.currency))
                part.value[place] += counts[place].toLong() * found.worth
                part.copies[place] += counts[place]
                sums.cover(key.cardVersion, place, counts[place])
            }
            val was = yesterday
            if (found != null && was != null && found.series.id == was.series.id) {
                val part = sums.findPart(PriceOrigin(found.series.source, found.series.currency))
                part.fromPrices[place] += minOf(counts[place], counts[place - 1]).toLong() * (found.worth - was.worth)
            }
            yesterday = found
        }
    }

    private fun findPrices(
        series: List<DatedGradedSeries>,
        before: Long,
        size: Int,
    ): Map<Int, SeriesPrices> {
        val prices = series.associate { it.id to SeriesPrices(size) }
        val dayBefore = before.toInt()
        for (point in gradedSeriesRepository.findPricesOn(prices.keys.toTypedArray(), dayBefore)) {
            prices.getValue(point.seriesId).put(0, point.market, point.low)
        }
        val points =
            gradedSeriesRepository.findPricesBetween(
                seriesIds = prices.keys.toTypedArray(),
                dayBefore = dayBefore,
                endDay = dayBefore + size,
                mostDays = size,
            )
        for (point in points) {
            prices.getValue(point.seriesId).put(point.day - dayBefore, point.market, point.low)
        }
        return prices
    }

    /** The price of a day, and the series it is from. */
    private class DatedPrice(
        val series: DatedGradedSeries,
        val worth: Int,
    )
}
