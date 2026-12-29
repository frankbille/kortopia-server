package dk.frankbille.kortopia.server.price.delivery

/** What a price is the price of. */
data class PriceKey(
    val cardId: String,
    val version: String,
)
