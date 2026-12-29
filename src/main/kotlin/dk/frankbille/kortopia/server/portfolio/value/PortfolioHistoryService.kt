package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.price.PriceSourceRepository
import org.springframework.stereotype.Service

private const val POINTS_AT_A_TIME = 100_000
private const val MOST_SERIES_AT_A_TIME = 1000
private const val CARDS_AT_A_TIME = 5000

/** Works out days from the copies and the prices. It only reads. */
@Service
class PortfolioHistoryService(
    private val priceSourceRepository: PriceSourceRepository,
    private val portfolioHoldingRepository: PortfolioHoldingRepository,
    private val portfolioValueRepository: PortfolioValueRepository,
    private val seriesPriceRepository: SeriesPriceRepository,
) {

    /** The days from [fromDay] to the newest delivery of each source. The days before it must be right already. */
    fun calculateDays(
        userId: String,
        fromDay: Int,
    ): List<ValueDay> {
        val lastDays =
            priceSourceRepository
                .findAll()
                .associate { PriceOrigin(it.id.source, it.id.currency) to it.day.toLong() }
        val last = lastDays.values.maxOrNull() ?: return emptyList()
        if (fromDay > last) {
            return emptyList()
        }

        val holdings = findHoldings(userId)
        val knownDays =
            portfolioValueRepository
                .findFirstDays(userId)
                .associate { PriceOrigin(it.source, it.currency) to it.day.toLong() }
        val held = findSeries(holdings)
        // A copy can have been added long before there were prices.
        val earliest = listOfNotNull(held.firstDay, knownDays.values.minOrNull()).minOrNull() ?: return emptyList()
        val first = maxOf(fromDay.toLong(), earliest)
        if (first > last) {
            return emptyList()
        }

        val before = first - 1
        val size = (last - before + 1).toInt()
        val sums = addUp(held.series, before, size)
        val copies = countPerDay(holdings.values.flatten(), before, size)

        return lastDays.flatMap { (origin, lastDay) ->
            val known = knownDays[origin]
            val sum = sums[origin] ?: if (known == null) return@flatMap emptyList() else OriginSums(size)
            // The days begin when a copy first had a price. One that has been given out stays, whatever became of it.
            val firstPriced = (1 until size).firstOrNull { sum.priced[it] > 0 }?.let { before + it }
            val begin = listOfNotNull(known, firstPriced).minOrNull() ?: return@flatMap emptyList()
            (maxOf(begin, first)..lastDay).map { day ->
                val place = (day - before).toInt()
                val fromPrices = sum.fromPrices[place].takeIf { day > begin }
                ValueDay(
                    source = origin.source,
                    currency = origin.currency,
                    day = day.toInt(),
                    value = sum.value[place],
                    copies = copies[place],
                    unpriced = copies[place] - sum.priced[place],
                    olderPrice = sum.older[place],
                    fromPrices = fromPrices,
                    fromCards = fromPrices?.let { sum.value[place] - sum.value[place - 1] - it },
                )
            }
        }
    }

    private fun findHoldings(userId: String): Map<CardVersion, List<Holding>> {
        val past =
            portfolioHoldingRepository
                .findPast(userId)
                .groupBy { it.copyId }
        val holdings = Holdings()
        for (copy in portfolioHoldingRepository.findCopies(userId)) {
            holdings.addCopy(copy, past[copy.id].orEmpty())
        }
        return holdings.findByCardVersion()
    }

    /** The prices there are for what is held, and the first day of any of them. */
    private fun findSeries(holdings: Map<CardVersion, List<Holding>>): SeriesOfHoldings {
        val series = ArrayList<HeldSeries>()
        var firstDay: Long? = null
        val cardIds =
            holdings.keys
                .map { it.cardId }
                .distinct()
        for (part in cardIds.chunked(CARDS_AT_A_TIME)) {
            for (dated in seriesPriceRepository.findSeries(part.toTypedArray())) {
                val holding = holdings[CardVersion(dated.cardId, dated.version)] ?: continue
                series += HeldSeries(dated.id, PriceOrigin(dated.source, dated.currency), holding)
                dated.firstDay?.toLong()?.let { firstDay = minOf(firstDay ?: it, it) }
            }
        }
        return SeriesOfHoldings(series, firstDay)
    }

    private fun addUp(
        series: List<HeldSeries>,
        before: Long,
        size: Int,
    ): Map<PriceOrigin, OriginSums> {
        val sums = HashMap<PriceOrigin, OriginSums>()
        // As many at a time as fit in little memory, however many years it is.
        for (part in series.chunked((POINTS_AT_A_TIME / size).coerceIn(1, MOST_SERIES_AT_A_TIME))) {
            val prices = findPrices(part, before, size)
            for (one in part) {
                sums
                    .getOrPut(one.origin) { OriginSums(size) }
                    .add(one, prices.getValue(one.id), before)
            }
        }
        return sums
    }

    private fun findPrices(
        series: List<HeldSeries>,
        before: Long,
        size: Int,
    ): Map<Int, SeriesPrices> {
        val prices = series.associate { it.id to SeriesPrices(size) }
        val dayBefore = before.toInt()
        for (point in seriesPriceRepository.findPricesOn(prices.keys.toTypedArray(), dayBefore)) {
            prices.getValue(point.seriesId).put(0, point.market, point.low)
        }
        val points =
            seriesPriceRepository.findPricesBetween(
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

    private class SeriesOfHoldings(
        val series: List<HeldSeries>,
        val firstDay: Long?,
    )
}
