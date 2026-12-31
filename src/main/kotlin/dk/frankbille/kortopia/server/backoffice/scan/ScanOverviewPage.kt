package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Paging

data class ScanOverviewPage(
    val isReceiving: Boolean,
    val keptDays: Long,
    /** Versions of the app. Null where there is only one. */
    val apps: List<Choice>?,
    val all: ScanGroup,
    val asked: AskedCount,
    val splits: List<Choice>,
    val split: ScanSplit,
    val rows: List<ScanRow>,
    val paging: Paging,
)
