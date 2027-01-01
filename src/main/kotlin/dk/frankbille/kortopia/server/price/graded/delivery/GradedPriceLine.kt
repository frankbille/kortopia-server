package dk.frankbille.kortopia.server.price.graded.delivery

/** `GradedPriceLine` in the contract. */
data class GradedPriceLine(
    val card: String? = null,
    val version: String? = null,
    val company: String? = null,
    val grade: String? = null,
    val market: Long? = null,
    val low: Long? = null,
)
