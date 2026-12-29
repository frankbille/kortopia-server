package dk.frankbille.kortopia.server.price.delivery

/** `PriceLine` in the contract. */
data class PriceLine(
    val card: String? = null,
    val version: String? = null,
    val market: Long? = null,
    val low: Long? = null,
)
