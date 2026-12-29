package dk.frankbille.kortopia.server.price

data class PriceSeriesResponse(
    val version: String,
    val source: String,
    val currency: String,
    val points: List<PricePointResponse>,
)
