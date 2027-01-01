package dk.frankbille.kortopia.server.portfolio.graded

/** A line of `GradedCard` in the contract: what somebody has, and nothing about who. */
data class GradedCard(
    val card: String,
    val version: String,
    val company: String,
    val grade: String,
)
