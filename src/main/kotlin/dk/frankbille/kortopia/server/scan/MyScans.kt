package dk.frankbille.kortopia.server.scan

/** What users are told about their own scans. */
class MyScans(
    val isReceiving: Boolean,
    val collection: Long,
    val count: ScanCount,
    val keptDays: Long,
    val mostScans: Long,
)
