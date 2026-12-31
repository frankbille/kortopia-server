package dk.frankbille.kortopia.server.scan

/** How much the server has of a user. */
data class ScanCount(
    val scans: Long,
    val replays: Long,
)
