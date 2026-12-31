package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Choice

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
    val table: LimitTable,
)
