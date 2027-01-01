package dk.frankbille.kortopia.server.price.delivery

/** Where the prices of one kind are, for a delivery that compares its own with them. */
interface PriceStore {

    fun findPresentCardIds(cardIds: Collection<String>): Set<String>

    fun findPrices(
        cardIds: Collection<String>,
        priceDay: PriceDay,
    ): List<StoredPrice>

    fun findPoints(
        seriesIds: Collection<Int>,
        priceDay: PriceDay,
    ): List<StoredPoint>

    fun findHighestSeriesId(): Int

    fun savePrices(
        comparison: PriceComparison,
        priceDay: PriceDay,
    )
}
