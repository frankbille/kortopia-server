package dk.frankbille.kortopia.server.portfolio.value

/** As many series at a time as fit in little memory, however many years it is. */
fun findSeriesAtATime(days: Int): Int = (POINTS_AT_A_TIME / days).coerceIn(1, MOST_SERIES_AT_A_TIME)

/** How many cards are asked about at a time. */
const val CARDS_ASKED_AT_A_TIME = 5000

private const val POINTS_AT_A_TIME = 100_000
private const val MOST_SERIES_AT_A_TIME = 1000
