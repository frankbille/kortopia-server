package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.portfolio.copy.CardCondition

private const val WHOLE_PRICE = 100

/**
 * What one copy is worth, or null without a price: its [share] of the usual price, rounded up to a whole hundredth. The
 * lowest offer is whole for every condition, as it already is what the cheapest copy costs.
 *
 * The app has the same rule (`CardPrices.value`), and the two have to agree. When it changes, all days have to be worked
 * out again: see "The price for a condition" in docs/ARCHITECTURE.md.
 */
fun calculateWorth(
    market: Int?,
    low: Int?,
    share: Int,
): Int? = market?.let { Math.ceilDiv(it.toLong() * share, WHOLE_PRICE).toInt() } ?: low

/**
 * In percent. A graded copy has the price as it is, whatever its condition: the grade says how good it is. So has one whose
 * condition isn't set. Copies with the same share are the same to the price.
 *
 * @param gradingCompany null for a copy that isn't graded
 */
fun findShare(
    condition: CardCondition?,
    gradingCompany: String?,
): Int = condition?.share?.takeIf { gradingCompany == null } ?: WHOLE_PRICE
