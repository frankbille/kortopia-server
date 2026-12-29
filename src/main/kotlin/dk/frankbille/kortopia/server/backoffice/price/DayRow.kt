package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.PriceDay

/** A line in the list of days. [came] is what cards that got or lost a price did to the value. */
data class DayRow(
    val day: PriceDay,
    val came: Long?,
)
