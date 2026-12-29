package dk.frankbille.kortopia.server.backoffice.price

private const val DAYS_IN_A_WEEK = 7L
private const val DAYS_IN_A_MONTH = 30L

/** How long ago the prices are compared with. The names are in the address. */
enum class Since(
    val key: String?,
    val title: String,
    val days: Long,
) {

    DAY(null, "The day before", 1),
    WEEK("week", "A week", DAYS_IN_A_WEEK),
    MONTH("month", "A month", DAYS_IN_A_MONTH),
}
