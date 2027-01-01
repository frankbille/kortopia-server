package dk.frankbille.kortopia.server.portfolio.value

/** A day as it is with graded prices. Two are equal when all of it is, as with [ValueDay]. */
data class GradedValueDay(
    val day: ValueDay,
    val graded: List<GradedPart>,
)
