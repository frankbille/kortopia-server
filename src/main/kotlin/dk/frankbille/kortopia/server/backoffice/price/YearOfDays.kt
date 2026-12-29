package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Paging

/** One year of the days with prices. */
data class YearOfDays(
    val years: List<Choice>,
    val year: Int,
    val troubles: List<Trouble>,
    val months: List<CalendarMonth>,
    val currency: String,
    val paging: Paging,
    val rows: List<DayRow>,
)
