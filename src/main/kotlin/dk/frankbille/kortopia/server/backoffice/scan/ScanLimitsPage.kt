package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Choice

private const val FEWEST_RIGHT = 30
private const val FEWEST_WRONG = 10
private const val FEWEST_CARDS = 10

data class ScanLimitsPage(
    val apps: List<Choice>?,
    /** Empty before there is anything to show. */
    val rules: List<Choice>,
    val measures: List<Choice>,
    val measure: LimitMeasure,
    /** Whether it is about the scans where the scanner asked. */
    val isAboutAsked: Boolean,
    /** Of all with this rule. */
    val group: ScanGroup,
    /** How many different cards what is in the table is of, with those that are left out because of the same picture. */
    val cards: Long,
    val table: LimitTable,
) {

    /** With fewer, a share would say more than anybody knows. */
    val isEnough
        get() = table.right >= FEWEST_RIGHT && table.wrong >= FEWEST_WRONG && cards >= FEWEST_CARDS
}
