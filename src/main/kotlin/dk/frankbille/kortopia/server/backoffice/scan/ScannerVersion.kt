package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Format

/** A version of the app with certain data, as replays have it. */
data class ScannerVersion(
    val app: String,
    val data: String,
    val replays: Long,
    val lastReceivedAt: Long,
) {

    /** In the address. Neither part can have this character. */
    val key
        get() = "$app~$data"

    /** `1.0 (12), 42,600 cards` */
    val title: String
        get() {
            val cards = data.substringAfter('/').toLong()
            return "$app, ${Format.count(cards, "card")}"
        }

    val method
        get() = data.substringBefore('/')
}
