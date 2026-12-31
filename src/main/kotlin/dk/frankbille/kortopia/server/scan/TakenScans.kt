package dk.frankbille.kortopia.server.scan

/** What became of what was sent. */
class TakenScans(
    val count: ScanCount,
    val refused: List<RefusedScan>,
)
