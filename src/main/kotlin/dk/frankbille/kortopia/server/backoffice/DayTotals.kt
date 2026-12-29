package dk.frankbille.kortopia.server.backoffice

/** The prices of a day in one language, or in several. What the columns are is written at `price_day` in the migration. */
data class DayTotals(
    val prices: Long = 0,
    val value: Long = 0,
    val before: Long? = null,
    val compared: Long = 0,
    val rose: Long = 0,
    val fell: Long = 0,
    val fromPrices: Long = 0,
) {

    val same
        get() = compared - rose - fell

    operator fun plus(other: DayTotals) =
        DayTotals(
            prices = prices + other.prices,
            value = value + other.value,
            before = before ?: other.before,
            compared = compared + other.compared,
            rose = rose + other.rose,
            fell = fell + other.fell,
            fromPrices = fromPrices + other.fromPrices,
        )
}
