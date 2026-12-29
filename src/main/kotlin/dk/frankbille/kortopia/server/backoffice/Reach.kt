package dk.frankbille.kortopia.server.backoffice

private const val DAYS_IN_A_YEAR = 365L
private const val DAYS_IN_A_QUARTER = 91L

/** How far back a chart or a list goes. The names are in the address. */
enum class Reach(
    val key: String?,
    val title: String,
    val days: Long?,
) {

    YEAR(null, "A year", DAYS_IN_A_YEAR),
    QUARTER("3-months", "3 months", DAYS_IN_A_QUARTER),
    ALL("all", "All days", null),
    ;

    /** The first day of it. */
    fun findFirstDay(lastDay: Long): Long = if (days == null) 0 else lastDay - days

    companion object {

        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: YEAR

        fun buildChoices(
            here: Reach,
            buildAddress: (Reach) -> String,
        ) = listOf(QUARTER, YEAR, ALL).map { Choice(it.title, buildAddress(it), it == here) }
    }
}
