package dk.frankbille.kortopia.server.scan

/** A scan that was sent and has the right form. Whether the server has the cards isn't known yet. */
data class CheckedScan(
    val id: String,
    val revision: Int,
    val scannedAt: Long,
    val app: String,
    val device: String,
    val data: String,
    val answer: ScannerAnswer,
    val truth: KnownTruth,
)
