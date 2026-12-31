package dk.frankbille.kortopia.server.scan

data class TakenScansResponse(
    val scans: Long,
    val replays: Long,
    val refused: List<RefusedScanResponse>,
) {

    constructor(taken: TakenScans) : this(
        scans = taken.count.scans,
        replays = taken.count.replays,
        refused = taken.refused.map(::RefusedScanResponse),
    )
}
