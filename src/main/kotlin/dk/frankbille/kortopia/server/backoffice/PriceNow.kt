package dk.frankbille.kortopia.server.backoffice

/** A price as it is now. [behind] is how many days older it is than the newest from the same source. */
data class PriceNow(
    val version: String,
    val source: String,
    val currency: String,
    val day: Long,
    val market: Long?,
    val low: Long?,
    val behind: Long,
) {

    /** What a card is worth, as in the app: what it usually costs, else the lowest offer. */
    val text: String?
        get() = (market ?: low)?.let { Format.amount(it, currency) }

    val isStopped
        get() = behind >= DAYS_UNTIL_STOPPED

    companion object {

        /**
         * After this many days without a card in what a source sends, it no longer counts as having a price. A day
         * that came in part doesn't matter.
         */
        const val DAYS_UNTIL_STOPPED = 7
    }
}
