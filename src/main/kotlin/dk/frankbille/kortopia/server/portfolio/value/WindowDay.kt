package dk.frankbille.kortopia.server.portfolio.value

/** A day, and where it is in its [DayWindow]. */
class WindowDay(
    val place: Int,
    val isFirst: Boolean,
    val day: ValueDay,
)
