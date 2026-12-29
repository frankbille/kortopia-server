package dk.frankbille.kortopia.server.backoffice

/** Every day from the first one with prices, also those without any. In [language], or in all of them. */
class PriceDays(
    val origin: Origin,
    val language: String?,
    val languages: List<String>,
    val days: List<PriceDay>,
) {

    /** The last day with prices. */
    val newest: PriceDay? = days.lastOrNull { !it.isMissing }

    /** The last where they weren't only a part. */
    val newestWhole: PriceDay? = days.lastOrNull { it.isWhole }

    /** The last whole day that is at least [ago] days before [day]. */
    fun findWholeDayBefore(
        day: Long,
        ago: Long,
    ): PriceDay? = days.lastOrNull { it.isWhole && it.day <= day - ago }
}
