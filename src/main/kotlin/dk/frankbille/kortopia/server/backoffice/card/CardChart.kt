package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.CardPriceSeries
import dk.frankbille.kortopia.server.backoffice.Chart
import dk.frankbille.kortopia.server.backoffice.ChartSeries
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.Origin
import dk.frankbille.kortopia.server.backoffice.PricePoint

private const val RANGES_SHOWN = 6

/** The prices of one version of a card over time, as a chart and in words. */
class CardChart(
    val version: String,
    val origin: Origin,
    val chart: Chart?,
    val points: List<PricePoint>,
    highest: PricePoint?,
    lowest: PricePoint?,
    gaps: List<Long>,
) {

    val currency
        get() = origin.currency

    /** Of the usual price, or of the lowest offer where there never was another. */
    val summary: String = summarise(highest, lowest)

    /** `No price on 3 days: 4 June 2030, 9–10 June 2030.` */
    val missing: String? = describeGaps(gaps)

    private fun summarise(
        highest: PricePoint?,
        lowest: PricePoint?,
    ): String {
        if (highest == null || lowest == null) {
            return "No price in this time."
        }
        val what = if (highest.market == null) "The lowest offer" else "The usual price"
        val highestText = Format.amount(highest.market ?: highest.low!!, currency)
        val lowestText = Format.amount(lowest.market ?: lowest.low!!, currency)
        return if (highestText == lowestText) {
            "$what was $highestText all the time."
        } else {
            "$what was highest on ${Format.day(highest.day)}, $highestText, " +
                "and lowest on ${Format.day(lowest.day)}, $lowestText."
        }
    }

    private fun describeGaps(gaps: List<Long>): String? {
        val ranges = Format.ranges(gaps)
        if (ranges.isEmpty()) {
            return null
        }
        val count = Format.count(gaps.size.toLong(), "day")
        val shown = ranges.take(RANGES_SHOWN).joinToString(", ")
        val more = if (ranges.size > RANGES_SHOWN) " and more" else ""
        return "No price on $count: $shown$more."
    }

    companion object {

        /** All have the same days from side to side, so that they can be compared. */
        fun drawAll(
            history: List<CardPriceSeries>,
            newest: Map<Origin, Long>,
        ): List<CardChart> {
            val first = history.minOfOrNull { it.points.first().day } ?: return emptyList()
            val last =
                history
                    .maxOf { newest[it.origin] ?: 0 }
                    .coerceAtLeast(history.maxOf { it.points.last().day })
            return history.map { draw(it, first, last, newest) }
        }

        private fun draw(
            series: CardPriceSeries,
            first: Long,
            last: Long,
            newest: Map<Origin, Long>,
        ): CardChart {
            val version = series.version
            val origin = series.origin
            val all = series.points
            val there = all.filter { it.market != null || it.low != null }
            val usual = there.filter { it.market != null }
            val main = usual.ifEmpty { there }
            val days =
                there
                    .map { it.day }
                    .toSet()
            val lines =
                listOf(
                    ChartSeries("Usual price", "main", findAmounts(there) { it.market }),
                    ChartSeries("Lowest offer", "other", findAmounts(there) { it.low }),
                )
            val label =
                "The price of $version in ${origin.currency} from ${Format.day(first)} to ${Format.day(last)}"
            val firstWithAmount = there.ifEmpty { all }.first().day
            return CardChart(
                version = version,
                origin = origin,
                chart = Chart.lines(label, first, last, lines, emptyList(), Format::scale),
                points = all.asReversed(),
                highest = main.maxByOrNull { it.market ?: it.low!! },
                lowest = main.minByOrNull { it.market ?: it.low!! },
                gaps = (firstWithAmount..(newest[origin] ?: last)).filter { it !in days },
            )
        }

        private fun findAmounts(
            points: List<PricePoint>,
            amount: (PricePoint) -> Long?,
        ): Map<Long, Long> =
            points
                .mapNotNull { point -> amount(point)?.let { point.day to it } }
                .toMap()
    }
}
