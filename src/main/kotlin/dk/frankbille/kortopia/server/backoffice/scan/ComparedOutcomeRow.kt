package dk.frankbille.kortopia.server.backoffice.scan

data class ComparedOutcomeRow(
    val outcome: String,
    val older: Long,
    val newer: Long,
)
