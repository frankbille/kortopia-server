package dk.frankbille.kortopia.server.backoffice

data class PriceDay(
    val day: Long,
    val totals: DayTotals,
    val byLanguage: Map<String, DayTotals>,
    val tooFew: List<TooFew>,
) {

    val isMissing
        get() = totals.prices == 0L

    val isPart
        get() = !isMissing && tooFew.isNotEmpty()

    /** Then it says something about the prices, and not only about what came. */
    val isWhole
        get() = !isMissing && !isPart
}
