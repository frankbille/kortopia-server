package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.feed.Change

/** Compares prices that were delivered with those that are there, and collects what has to be written. */
class PriceComparison(
    private val priceDay: PriceDay,
    private val change: Change,
    private val takeSeriesId: () -> Int,
) {

    val latestPrices = mutableListOf<StoredPrice>()
    val points = mutableListOf<StoredPoint>()

    fun add(price: DeliveredPrice) {
        val seriesId = takeSeriesId()
        latestPrices.add(StoredPrice(seriesId, price.key, priceDay.epochDay, price.amounts, change.revision))
        points.add(StoredPoint(seriesId, price.amounts))
    }

    /** @param point what the series was on the day before now, if it was anything */
    fun compare(
        price: DeliveredPrice,
        stored: StoredPrice,
        point: StoredPoint?,
    ) {
        if (point?.amounts != price.amounts) {
            points.add(StoredPoint(stored.seriesId, price.amounts))
        }
        // An older day only corrects the history. Phones only hear of an amount that is another, not of a new day.
        val isAnotherPrice = price.amounts != stored.amounts
        if (isAnotherPrice && priceDay.epochDay >= stored.day) {
            latestPrices.add(
                stored.copy(day = priceDay.epochDay, amounts = price.amounts, revision = change.revision),
            )
        } else if (priceDay.epochDay > stored.day) {
            latestPrices.add(stored.copy(day = priceDay.epochDay))
        }
    }
}
