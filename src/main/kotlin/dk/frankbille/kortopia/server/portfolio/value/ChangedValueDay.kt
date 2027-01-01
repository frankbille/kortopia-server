package dk.frankbille.kortopia.server.portfolio.value

/** A day as it is in the database, with the number of its last change. */
class ChangedValueDay(
    val source: String,
    val currency: String,
    val day: Int,
    val value: Long,
    val copies: Int,
    val unpriced: Int,
    val olderPrice: Int,
    val fromPrices: Long?,
    val fromCards: Long?,
    val revision: Long,
    /** The graded parts as JSON, or null for a day without graded prices. */
    val graded: String?,
) {

    constructor(
        source: String,
        currency: String,
        day: Int,
        value: Long,
        copies: Int,
        unpriced: Int,
        olderPrice: Int,
        fromPrices: Long?,
        fromCards: Long?,
        revision: Long,
    ) : this(source, currency, day, value, copies, unpriced, olderPrice, fromPrices, fromCards, revision, null)

    fun toValueDay() = ValueDay(source, currency, day, value, copies, unpriced, olderPrice, fromPrices, fromCards)
}
