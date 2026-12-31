package dk.frankbille.kortopia.server.backoffice.scan

/** A line in the table of what the scans are split by. */
data class ScanRow(
    val title: String,
    val note: String?,
    val address: String?,
    val group: ScanGroup,
)
