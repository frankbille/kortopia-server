package dk.frankbille.kortopia.server.portfolio.value

private const val NONE = -1

/** The prices of one series, a place for each day. Arrays, for speed. */
class SeriesPrices(
    size: Int,
) {

    private val markets = IntArray(size)
    private val lows = IntArray(size)
    private val isThere = BooleanArray(size)

    fun put(
        place: Int,
        market: Int?,
        low: Int?,
    ) {
        markets[place] = market ?: NONE
        lows[place] = low ?: NONE
        isThere[place] = true
    }

    /** Whether there is a point for the day, with or without an amount. */
    fun hasPoint(place: Int): Boolean = isThere[place]

    /** Null without a price. Only for a day that has a point. */
    fun findWorth(
        place: Int,
        grade: String,
    ): Int? = calculateWorth(markets[place].takeIf { it != NONE }, lows[place].takeIf { it != NONE }, grade)
}
