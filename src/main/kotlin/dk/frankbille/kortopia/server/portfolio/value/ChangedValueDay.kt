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
) {

    fun toValueDay() = ValueDay(source, currency, day, value, copies, unpriced, olderPrice, fromPrices, fromCards)
}
