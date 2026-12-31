package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Choice

data class ScanVersionsPage(
    val newer: List<Choice>,
    val older: List<Choice>,
    /** Null while there are less than two. */
    val comparison: ScanComparison?,
)
