package dk.frankbille.kortopia.server.backoffice.overview

/** The prices come every day. Yesterday's are the newest until today's have come. */
private const val OLD = 2L

/** The newest day of prices from a source, and how many days before today that is. */
data class PriceSourceRow(
    val source: String,
    val currency: String,
    val day: Long,
    val age: Long,
) {

    val isOld
        get() = age >= OLD
}
