package dk.frankbille.kortopia.server.price.statistics

class PricedPoint(
    val series: Long,
    val source: String,
    val currency: String,
    val language: String,
    val day: Long,
    val market: Long?,
    val low: Long?,
) {

    val worth get() = market ?: low
}
