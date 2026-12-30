package dk.frankbille.kortopia.server.backoffice.overview

data class OverviewPage(
    val now: Long,
    val problems: List<String>,
    val version: String,
    val arrivals: List<Arrival>,
    val sources: List<PriceSourceRow>,
    val sets: Long,
    val cards: Long,
    /** Cards that have one. */
    val pictures: Long,
    /** Cards that have one of the newest method. */
    val fingerprints: Long,
    val pictureBytes: Long,
    val prices: Long,
    val history: RowCount,
    val users: Long,
    val turnedOff: Long,
    val databaseBytes: Long,
    val freeBytes: Long,
    val diskBytes: Long,
)
