package dk.frankbille.kortopia.server.scan

/** A replay that was sent and has the right form. */
data class CheckedReplay(
    val scanId: String,
    val app: String,
    val data: String,
    val answer: ScannerAnswer,
)
