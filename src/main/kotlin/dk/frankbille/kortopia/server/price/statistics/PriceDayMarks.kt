package dk.frankbille.kortopia.server.price.statistics

/** A day that has to be worked out, and how many times it was marked when that was read. */
class PriceDayMarks(
    val day: Int,
    val marks: Long,
    val isNextDayToFollow: Boolean,
)
