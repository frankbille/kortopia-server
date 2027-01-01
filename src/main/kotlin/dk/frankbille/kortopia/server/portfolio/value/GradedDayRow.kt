package dk.frankbille.kortopia.server.portfolio.value

/** A day with graded prices as it is written. */
class GradedDayRow(
    val day: ValueDay,
    /** A list of [GradedPart] as JSON. */
    val graded: String,
)
