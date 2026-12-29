package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.PriceDay

/** A day in a calendar. Without [day] it is outside the month, or there is nothing to say about it. */
data class CalendarDay(
    val number: Int?,
    val day: PriceDay?,
) {

    val style
        get() =
            when {
                day == null -> "off"
                day.isMissing -> "none"
                day.isPart -> "part"
                else -> null
            }
}
