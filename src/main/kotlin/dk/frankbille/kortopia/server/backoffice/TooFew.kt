package dk.frankbille.kortopia.server.backoffice

/** A language with far fewer prices on a day than it [usually] has. */
data class TooFew(
    val language: String,
    val prices: Long,
    val usually: Long,
) {

    /** `English 1,200 of about 32,000` */
    val text: String
        get() {
            val came = if (prices == 0L) "none" else Format.number(prices)
            return "${Format.language(language)} $came of ${Format.about(usually)}"
        }
}
