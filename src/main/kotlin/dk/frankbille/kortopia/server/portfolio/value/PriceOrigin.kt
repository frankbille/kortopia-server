package dk.frankbille.kortopia.server.portfolio.value

/** Where prices come from, and in what currency. Two of them are never added together. */
data class PriceOrigin(
    val source: String,
    val currency: String,
)
