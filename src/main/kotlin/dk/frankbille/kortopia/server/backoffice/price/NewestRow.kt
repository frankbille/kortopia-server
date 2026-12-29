package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.DayTotals
import dk.frankbille.kortopia.server.backoffice.Origin
import dk.frankbille.kortopia.server.backoffice.TooFew

/** What came on the newest day in one language. */
data class NewestRow(
    val origin: Origin,
    val language: String,
    val day: Long,
    val totals: DayTotals,
    val tooFew: TooFew?,
)
