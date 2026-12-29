package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.Origin

private const val ENOUGH = 10
private const val SMALL = 5

/**
 * What is said about somebody's portfolio. Only numbers, and none that tell which cards it is.
 *
 * The backoffice also knows what each card costs, so an exact value can be looked up: with one card at once, and with
 * many each time one is added. That is why the value is only roughly said, and why neither it, the languages nor what
 * has no price is said about fewer than 10 different cards. A small number of cards in a language or without a price
 * is only said to be small, as there can be few such cards to choose from. A source that has prices for less than half
 * of the cards isn't mentioned: one with a price for a single card would tell whether somebody has it.
 *
 * It isn't proof against an administrator who delivers false prices to find out. That is seen by all, and is in the
 * list of deliveries.
 */
class PortfolioNumbers(
    val copies: Long,
    val different: Long,
    val changedAt: Long?,
    private val exact: ExactPortfolio,
) {

    val isEnough
        get() = different >= ENOUGH

    val values: List<PortfolioValueRow>
        get() {
            if (!isEnough) {
                return emptyList()
            }
            return exact
                .values
                .filter { it.priced * 2 >= copies }
                .map {
                    PortfolioValueRow(
                        origin = Origin(it.source, it.currency),
                        value = Format.roughly(it.value, it.currency),
                        unpriced = describeNumber(copies - it.priced),
                    )
                }
        }

    /** The most first. Those that the server doesn't know the card of have no language. */
    val languages: List<PortfolioLanguageRow>
        get() {
            if (!isEnough) {
                return emptyList()
            }
            return exact
                .languages
                .sortedWith(
                    compareByDescending<LanguageCount> { if (it.copies < SMALL) 0L else it.copies }
                        .thenBy(nullsLast()) { it.language },
                ).map {
                    PortfolioLanguageRow(
                        language = it.language?.let(Format::language) ?: "Cards the server doesn't have",
                        copies = describeNumber(it.copies),
                    )
                }
        }

    override fun toString() = "$copies copies"

    private fun describeNumber(number: Long): String =
        if (number < SMALL) "Fewer than $SMALL" else Format.number(number)
}
