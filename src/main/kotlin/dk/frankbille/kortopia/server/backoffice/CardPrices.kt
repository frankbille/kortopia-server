package dk.frankbille.kortopia.server.backoffice

/** The prices of one version of a card over time, as a chart and in words. */
class CardChart(val version: String, val origin: Origin, val chart: Chart?, val points: List<PricePoint>, highest: PricePoint?, lowest: PricePoint?, gaps: List<Long>) {
    val currency get() = origin.currency

    /** Of the usual price, or of the lowest offer where there never was another. */
    val summary: String = if (highest == null || lowest == null) "No price in this time." else {
        val what = if (highest.market == null) "The lowest offer" else "The usual price"
        fun text(point: PricePoint) = Format.amount(point.market ?: point.low!!, currency)
        if (text(highest) == text(lowest)) "$what was ${text(highest)} all the time." else
            "$what was highest on ${Format.day(highest.day)}, ${text(highest)}, and lowest on ${Format.day(lowest.day)}, ${text(lowest)}."
    }

    /** `No price on 3 days: 4 June 2030, 9–10 June 2030.` */
    val missing: String? = Format.ranges(gaps).takeIf { it.isNotEmpty() }?.let { "No price on ${Format.count(gaps.size.toLong(), "day")}: ${it.take(SHOWN).joinToString(", ")}${if (it.size > SHOWN) " and more" else ""}." }

    companion object {
        private const val SHOWN = 6

        /** All have the same days from side to side, so that they can be compared. */
        fun of(points: Map<Triple<String, String, String>, List<PricePoint>>, newest: Map<Origin, Long>): List<CardChart> {
            val first = points.values.minOfOrNull { it.first().day } ?: return emptyList()
            val last = points.keys.maxOf { newest[Origin(it.second, it.third)] ?: 0 }.coerceAtLeast(points.values.maxOf { it.last().day })
            return points.map { (key, all) ->
                val (version, source, currency) = key
                val there = all.filter { it.market != null || it.low != null }
                val usual = there.filter { it.market != null }
                val main = usual.ifEmpty { there }
                fun of(amount: (PricePoint) -> Long?) = there.mapNotNull { point -> amount(point)?.let { point.day to it } }.toMap()
                val days = there.map { it.day }.toSet()
                CardChart(
                    version, Origin(source, currency),
                    Chart.lines(
                        "The price of $version in $currency from ${Format.day(first)} to ${Format.day(last)}", first, last,
                        listOf(ChartSeries("Usual price", "main", of { it.market }), ChartSeries("Lowest offer", "other", of { it.low })), emptyList(), Format::scale,
                    ),
                    all.asReversed(), main.maxByOrNull { it.market ?: it.low!! }, main.minByOrNull { it.market ?: it.low!! },
                    ((there.ifEmpty { all }.first().day)..(newest[Origin(source, currency)] ?: last)).filter { it !in days },
                )
            }
        }
    }
}
