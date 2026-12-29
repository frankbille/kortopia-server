package dk.frankbille.kortopia.server.backoffice

/** What one line of a chart is drawn from: the amount of each day that has one. */
data class ChartSeries(
    val name: String,
    /** A class in `style.css`, see [ChartLine]. */
    val style: String,
    val points: Map<Long, Long>,
)
