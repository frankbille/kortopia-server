package dk.frankbille.kortopia.server.scan

data class ScanCollectionResponse(
    val receiving: Boolean,
    val collection: Long,
    val scans: Long,
    val replays: Long,
    val keptDays: Long,
    val mostScans: Long,
) {

    constructor(mine: MyScans) : this(
        receiving = mine.isReceiving,
        collection = mine.collection,
        scans = mine.count.scans,
        replays = mine.count.replays,
        keptDays = mine.keptDays,
        mostScans = mine.mostScans,
    )
}
