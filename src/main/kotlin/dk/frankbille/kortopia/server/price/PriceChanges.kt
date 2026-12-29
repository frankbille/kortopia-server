package dk.frankbille.kortopia.server.price

data class PriceChanges(
    val cursor: String,
    val hasMore: Boolean,
    val sources: List<PriceSource>,
    val prices: List<PriceSeries>,
)
