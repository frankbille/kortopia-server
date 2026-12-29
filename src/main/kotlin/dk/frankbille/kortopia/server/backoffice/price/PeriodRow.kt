package dk.frankbille.kortopia.server.backoffice.price

/**
 * How the value of all cards changed from the day [from]: [fromPrices] is by the cards that have a price on both days,
 * and the rest is prices that came or went.
 */
data class PeriodRow(
    val title: String,
    val from: Long,
    val before: Long,
    val change: Long,
    val fromPrices: Long,
) {

    val fromCards
        get() = change - fromPrices
}
