package dk.frankbille.kortopia.server.backoffice.price

/** Which changes are asked for. */
data class ComparisonRequest(
    val since: Since,
    val isInPercent: Boolean,
    /** What the higher of the two prices is at least, in whole euro, or whatever the prices are in. */
    val atLeast: Long,
)
