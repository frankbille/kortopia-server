package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.backoffice.Chart.Companion.HEIGHT
import dk.frankbille.kortopia.server.backoffice.Chart.Companion.WIDTH

/** A line in a chart. [style] is a class in `style.css`, which also makes lines differ in more than their colour. A day without an amount isn't in [points]. */
class ChartLine(val name: String, val style: String, points: Map<Long, Long>, chart: Scale) {
    /** Only days that follow each other are joined, so a missing day is a gap. A day by itself is a dot, or a line as wide as a bar when it is the only one in the chart. */
    val path: String = points.keys.sorted().let { days ->
        val there = days.toSet()
        days.joinToString("") { day ->
            val place = "${chart.x(day)} ${chart.y(points.getValue(day))}"
            when {
                chart.first == chart.last -> "M100 ${chart.y(points.getValue(day))}H900"
                day - 1 in there -> "L$place"
                day + 1 in there -> "M$place"
                else -> "M${place}h0"
            }
        }
    }
}

/** From days and amounts to places in the picture, which is [WIDTH] wide and [HEIGHT] high and is then stretched to the page. */
class Scale(val first: Long, val last: Long, lowest: Long, highest: Long) {
    private val step: Long = generateSequence(1L) { it * 10 }.flatMap { if (it < 10) listOf(it, it * 2, it * 5) else listOf(it, it * 2, it * 5 / 2, it * 5) }.first { lowest / it * it + STEPS * it >= highest }
    private val bottom = lowest / step * step

    /** From the top. They are equally far apart, so the page needn't know where each is. */
    val marks: List<Long> = (STEPS downTo 0).map { bottom + it * step }
    val days: List<Long> = if (last - first < 2) (first..last).toList() else listOf(first, (first + last) / 2, last)

    fun x(day: Long): String = short(if (first == last) WIDTH / 2.0 else WIDTH * (day - first).toDouble() / (last - first))
    fun y(amount: Long): String = short(HEIGHT * (1 - (amount - bottom).toDouble() / (STEPS * step)))

    private companion object {
        const val STEPS = 4
        fun short(place: Double) = (Math.round(place * 10) / 10.0).toString().removeSuffix(".0")
    }
}

/**
 * A chart, drawn here as SVG and shown by `chart.html`, as the backoffice has no JavaScript. The amounts are only text on the page beside the picture, so that they are
 * as large on a phone as elsewhere. Whoever uses it also shows the numbers as text.
 *
 * @param label what it shows, for those who don't see it
 * @param write how the amounts on the scale are written
 */
class Chart private constructor(val label: String, val scale: Scale, val lines: List<ChartLine>, val bars: String?, val gaps: String, write: (List<Long>) -> List<String>) {
    val marks = write(scale.marks)
    val days = scale.days.map(Format::someDay)

    companion object {
        const val WIDTH = 1000
        const val HEIGHT = 250

        /** @param lines the name, the style, and the amount of each day that has one */
        fun lines(label: String, first: Long, last: Long, lines: List<Triple<String, String, Map<Long, Long>>>, gaps: Collection<Long>, write: (List<Long>) -> List<String>): Chart? {
            val amounts = lines.flatMap { it.third.values }
            if (amounts.isEmpty()) return null
            // What never changed is in the middle, and not on the edge of a scale in cents.
            val around = if (amounts.min() == amounts.max()) maxOf(1, amounts.max() / 10) else 0
            val scale = Scale(first, last, maxOf(0, amounts.min() - around), amounts.max() + around)
            return Chart(label, scale, lines.filter { it.third.isNotEmpty() }.map { (name, style, points) -> ChartLine(name, style, points, scale) }, null, bands(scale, gaps), write)
        }

        /** A bar for each day, from 0. */
        fun bars(label: String, first: Long, last: Long, points: Map<Long, Long>, gaps: Collection<Long>, write: (List<Long>) -> List<String>): Chart? {
            if (points.isEmpty()) return null
            val scale = Scale(first, last, 0, points.values.max())
            val half = half(scale) * 0.8
            val bars = points.keys.sorted().joinToString("") { day ->
                val x = scale.x(day).toDouble()
                "M${edge(x - half)} ${HEIGHT}V${scale.y(points.getValue(day))}H${edge(x + half)}V${HEIGHT}Z"
            }
            return Chart(label, scale, emptyList(), bars, bands(scale, gaps), write)
        }

        private fun bands(scale: Scale, days: Collection<Long>): String {
            val half = half(scale)
            return days.filter { it in scale.first..scale.last }.joinToString("") {
                val x = scale.x(it).toDouble()
                "M${edge(x - half)} 0H${edge(x + half)}V${HEIGHT}H${edge(x - half)}Z"
            }
        }

        private fun half(scale: Scale) = WIDTH / 2.0 / maxOf(1, scale.last - scale.first)
        private fun edge(x: Double) = "%.1f".format(java.util.Locale.ROOT, x.coerceIn(0.0, WIDTH.toDouble()))
    }
}
