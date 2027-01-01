package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.delivery.requireInLine
import dk.frankbille.kortopia.server.price.PriceAmounts

private const val HIGHEST_AMOUNT = 2_000_000_000

fun checkAmounts(
    market: Long?,
    low: Long?,
): PriceAmounts {
    for (amount in listOf(market, low)) {
        requireInLine(amount == null || amount in 0..HIGHEST_AMOUNT) {
            "An amount is from 0 to 2000000000, in hundredths"
        }
    }
    return PriceAmounts(market?.toInt(), low?.toInt())
}
