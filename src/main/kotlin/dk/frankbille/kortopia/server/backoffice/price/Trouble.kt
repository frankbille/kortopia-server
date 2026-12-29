package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.PriceDay

/** Days one after the other with the same thing wrong. */
data class Trouble(
    val first: Long,
    val last: Long,
    val day: PriceDay,
) {

    val text: String
        get() {
            val wrong =
                if (day.isMissing) {
                    "no prices"
                } else {
                    "only a part, " + day.tooFew.joinToString(", ") { it.text }
                }
            return Format.days(first, last) + ": " + wrong
        }
}
