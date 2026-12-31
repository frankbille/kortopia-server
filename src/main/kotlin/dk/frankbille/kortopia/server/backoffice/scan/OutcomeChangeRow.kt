package dk.frankbille.kortopia.server.backoffice.scan

data class OutcomeChangeRow(
    val older: String,
    val newer: String,
    val scans: Long,
)
