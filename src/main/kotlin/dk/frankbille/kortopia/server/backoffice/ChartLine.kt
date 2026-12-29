package dk.frankbille.kortopia.server.backoffice

/**
 * A line in a chart. [style] is a class in `style.css`, which also makes lines differ in more than their colour. A day
 * without an amount isn't in the points of the [series].
 */
class ChartLine(
    series: ChartSeries,
    scale: ChartScale,
) {

    val name = series.name
    val style = series.style

    /**
     * Only days that follow each other are joined, so a missing day is a gap. A day by itself is a dot, or a line as
     * wide as a bar when it is the only one in the chart.
     */
    val path: String = buildPath(series.points, scale)

    private fun buildPath(
        points: Map<Long, Long>,
        scale: ChartScale,
    ): String {
        val days = points.keys.sorted()
        val daysWithAmount = days.toSet()
        return days.joinToString("") { day ->
            val height = scale.placeAmount(points.getValue(day))
            val place = "${scale.placeDay(day)} $height"
            when {
                scale.first == scale.last -> "M100 ${height}H900"
                day - 1 in daysWithAmount -> "L$place"
                day + 1 in daysWithAmount -> "M$place"
                else -> "M${place}h0"
            }
        }
    }
}
