package dk.frankbille.kortopia.server.backoffice

import java.util.Locale

private const val WIDTH_OF_BAR = 0.8

/**
 * A chart, drawn here as SVG and shown by `chart.html`, as the backoffice has no JavaScript. The amounts are only text
 * on the page beside the picture, so that they are as large on a phone as elsewhere. Whoever uses it also shows the
 * numbers as text.
 *
 * @param label what it shows, for those who don't see it
 * @param writeMarks how the amounts on the scale are written
 */
class Chart private constructor(
    val label: String,
    val scale: ChartScale,
    val lines: List<ChartLine>,
    val bars: String?,
    val gaps: String,
    writeMarks: (List<Long>) -> List<String>,
) {

    val marks = writeMarks(scale.marks)
    val days = scale.days.map(Format::someDay)

    companion object {

        const val WIDTH = 1000
        const val HEIGHT = 250

        /** Null when no day has an amount. */
        fun lines(
            label: String,
            first: Long,
            last: Long,
            series: List<ChartSeries>,
            gaps: Collection<Long>,
            writeMarks: (List<Long>) -> List<String>,
        ): Chart? {
            val amounts = series.flatMap { it.points.values }
            if (amounts.isEmpty()) {
                return null
            }
            // What never changed is in the middle, and not on the edge of a scale in cents.
            val around = if (amounts.min() == amounts.max()) maxOf(1, amounts.max() / 10) else 0
            val scale = ChartScale(first, last, maxOf(0, amounts.min() - around), amounts.max() + around)
            val lines =
                series
                    .filter { it.points.isNotEmpty() }
                    .map { ChartLine(it, scale) }
            return Chart(label, scale, lines, null, drawGaps(scale, gaps), writeMarks)
        }

        /** A bar for each day, from 0. Null when no day has an amount. */
        fun bars(
            label: String,
            first: Long,
            last: Long,
            points: Map<Long, Long>,
            gaps: Collection<Long>,
            writeMarks: (List<Long>) -> List<String>,
        ): Chart? {
            if (points.isEmpty()) {
                return null
            }
            val scale = ChartScale(first, last, 0, points.values.max())
            val half = findHalfDay(scale) * WIDTH_OF_BAR
            val bars =
                points
                    .keys
                    .sorted()
                    .joinToString("") { day ->
                        val middle = scale.placeDay(day).toDouble()
                        val top = scale.placeAmount(points.getValue(day))
                        "M${writeWithin(middle - half)} ${HEIGHT}V${top}H${writeWithin(middle + half)}V${HEIGHT}Z"
                    }
            return Chart(label, scale, emptyList(), bars, drawGaps(scale, gaps), writeMarks)
        }

        private fun drawGaps(
            scale: ChartScale,
            days: Collection<Long>,
        ): String {
            val half = findHalfDay(scale)
            return days
                .filter { it in scale.first..scale.last }
                .joinToString("") {
                    val middle = scale.placeDay(it).toDouble()
                    val left = writeWithin(middle - half)
                    "M$left 0H${writeWithin(middle + half)}V${HEIGHT}H${left}Z"
                }
        }

        private fun findHalfDay(scale: ChartScale): Double = WIDTH / 2.0 / maxOf(1, scale.last - scale.first)

        private fun writeWithin(place: Double): String =
            "%.1f".format(Locale.ROOT, place.coerceIn(0.0, WIDTH.toDouble()))
    }
}
