package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.price.PriceSourceRepository
import org.springframework.stereotype.Service

/** Works out days from the copies and the prices. It only reads. */
@Service
class PortfolioHistoryService(
    private val priceSourceRepository: PriceSourceRepository,
    private val portfolioHoldingRepository: PortfolioHoldingRepository,
    private val portfolioValueRepository: PortfolioValueRepository,
    private val portfolioGradedValueRepository: PortfolioGradedValueRepository,
    private val seriesPriceRepository: SeriesPriceRepository,
    private val portfolioGradedHistoryService: PortfolioGradedHistoryService,
) {

    /** The days from [fromDay] to the newest delivery of each source. The days before it must be right already. */
    fun calculateDays(
        userId: String,
        fromDay: Int,
    ): PortfolioHistory {
        val none = PortfolioHistory(emptyList(), emptyList())
        val lastDays =
            priceSourceRepository
                .findAll()
                .associate { PriceOrigin(it.id.source, it.id.currency) to it.day.toLong() }
        val last = lastDays.values.maxOrNull() ?: return none
        if (fromDay > last) {
            return none
        }

        val holdings = findHoldings(userId)
        val knownDays = byOrigin(portfolioValueRepository.findFirstDays(userId))
        val knownGradedDays = byOrigin(portfolioGradedValueRepository.findFirstDays(userId))
        val held = findSeries(holdings.all)
        val gradedSeries = portfolioGradedHistoryService.findSeries(holdings.graded)
        // A copy can have been added long before there were prices.
        val earliest =
            listOfNotNull(
                held.firstDay,
                gradedSeries.mapNotNull { it.firstDay }.minOrNull()?.toLong(),
                knownDays.values.minOrNull(),
                knownGradedDays.values.minOrNull(),
            ).minOrNull() ?: return none
        val first = maxOf(fromDay.toLong(), earliest)
        if (first > last) {
            return none
        }

        val before = first - 1
        val size = (last - before + 1).toInt()
        val graded = portfolioGradedHistoryService.addUp(gradedSeries, holdings.graded, before, size)
        val sums = addUp(held.series, graded.covered, before, size)
        val window = DayWindow(before, countPerDay(holdings.all.values.flatten(), before, size))

        val days =
            lastDays.flatMap { (origin, lastDay) ->
                window.findDays(origin, lastDay, sums.ordinary[origin], knownDays[origin]).map { it.day }
            }
        val gradedDays =
            lastDays.flatMap { (origin, lastDay) ->
                window
                    .findDays(origin, lastDay, sums.withGraded[origin], knownGradedDays[origin], graded.copies)
                    .map { GradedValueDay(it.day, graded.findParts(it.place, it.isFirst)) }
            }
        return PortfolioHistory(days, gradedDays)
    }

    private fun byOrigin(firstDays: List<OriginFirstDay>) =
        firstDays.associate { PriceOrigin(it.source, it.currency) to it.day.toLong() }

    private fun findHoldings(userId: String): CardHoldings {
        val past =
            portfolioHoldingRepository
                .findPast(userId)
                .groupBy { it.copyId }
        val holdings = Holdings()
        val gradedHoldings = GradedHoldings()
        for (copy in portfolioHoldingRepository.findCopies(userId)) {
            holdings.addCopy(copy, past[copy.id].orEmpty())
            gradedHoldings.addCopy(copy, past[copy.id].orEmpty())
        }
        return CardHoldings(holdings.findByCardVersion(), gradedHoldings.findByKey())
    }

    /** The prices there are for what is held, and the first day of any of them. */
    private fun findSeries(holdings: Map<CardVersion, List<Holding>>): SeriesOfHoldings {
        val series = ArrayList<HeldSeries>()
        var firstDay: Long? = null
        val cardIds =
            holdings.keys
                .map { it.cardId }
                .distinct()
        for (part in cardIds.chunked(CARDS_ASKED_AT_A_TIME)) {
            for (dated in seriesPriceRepository.findSeries(part.toTypedArray())) {
                val cardVersion = CardVersion(dated.cardId, dated.version)
                val holding = holdings[cardVersion] ?: continue
                series += HeldSeries(dated.id, cardVersion, PriceOrigin(dated.source, dated.currency), holding)
                dated.firstDay?.toLong()?.let { firstDay = minOf(firstDay ?: it, it) }
            }
        }
        return SeriesOfHoldings(series, firstDay)
    }

    /** @param covered the copies that count with a graded price instead */
    private fun addUp(
        series: List<HeldSeries>,
        covered: Map<CardVersion, IntArray>,
        before: Long,
        size: Int,
    ): OriginViews {
        val ordinary = HashMap<PriceOrigin, OriginSums>()
        // Without a graded price, everything needn't be added up twice.
        val withGraded = if (covered.isEmpty()) ordinary else HashMap()
        for (part in series.chunked(findSeriesAtATime(size))) {
            val prices = findPrices(part, before, size)
            for (one in part) {
                val points = prices.getValue(one.id)
                ordinary
                    .getOrPut(one.origin) { OriginSums(size) }
                    .add(one, points, before)
                if (withGraded !== ordinary) {
                    withGraded
                        .getOrPut(one.origin) { OriginSums(size) }
                        .add(one, points, before, covered[one.cardVersion])
                }
            }
        }
        return OriginViews(ordinary, withGraded)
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
