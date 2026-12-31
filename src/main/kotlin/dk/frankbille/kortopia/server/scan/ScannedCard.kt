package dk.frankbille.kortopia.server.scan

/** What has to be known about a card to judge a scan. */
data class ScannedCard(
    val id: String,
    val body: String,
    val smallImage: String?,
    val largeImage: String?,
)
