package dk.frankbille.kortopia.server.backoffice.price

data class CalendarMonth(
    val title: String,
    val weeks: List<List<CalendarDay>>,
)
