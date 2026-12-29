package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.portfolio.copy.CardCondition

/**
 * What one copy is worth, or null without a price. The app has the same rule (`CardPrices.value`), and the two have to
 * agree. When it changes, all days have to be worked out again: see "The value of each day" in docs/ARCHITECTURE.md.
 */
@Suppress("UNUSED_PARAMETER") // The grade is for frankbille/kortopia#26.
fun calculateWorth(
    market: Int?,
    low: Int?,
    grade: String,
): Int? = market ?: low

/** What the price depends on in a copy's condition: nothing yet. Copies with the same grade are the same to the price. */
@Suppress("UNUSED_PARAMETER")
fun findGrade(condition: CardCondition?): String = ""
