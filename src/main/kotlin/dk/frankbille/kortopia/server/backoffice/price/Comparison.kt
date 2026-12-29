package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.PriceDay

/** The newest day beside an earlier one. */
data class Comparison(
    val sinces: List<Choice>,
    val orders: List<Choice>,
    val leasts: List<Choice>,
    val currency: String,
    val day: PriceDay?,
    /** Null when there is no whole day so long before. */
    val before: PriceDay?,
    val rises: List<MoveRow>,
    val falls: List<MoveRow>,
)
