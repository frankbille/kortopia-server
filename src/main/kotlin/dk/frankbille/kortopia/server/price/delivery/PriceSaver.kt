package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineErrorCode
import dk.frankbille.kortopia.server.delivery.ReadLine
import dk.frankbille.kortopia.server.feed.Change

/** Compares the prices of one delivery with those in [priceStore], writes what is new, and remembers it. */
class PriceSaver(
    private val priceDay: PriceDay,
    private val priceStore: PriceStore,
    /** Do phones hear of it when only the day is another? */
    private val isNewDayChange: Boolean,
) {

    /** Has it a price for a card that is there? */
    var hasGoodLine = false
        private set

    /** With a price that is new or another. */
    val changedCardIds: Set<String>
        get() = changed

    private val changed = HashSet<String>()

    /** Safe inside the feed's lock, as nobody else can add a series meanwhile. */
    private var nextSeriesId: Int? = null

    fun save(
        lines: List<ReadLine<DeliveredPrice>>,
        change: Change,
        tally: DeliveryTally,
    ) {
        val cardIds = lines.map { it.item.key.cardId }.distinct()
        val presentCardIds = priceStore.findPresentCardIds(cardIds)
        val storedPrices =
            priceStore
                .findPrices(cardIds, priceDay)
                .associateBy { it.key }
        val storedPoints =
            priceStore
                .findPoints(storedPrices.values.map { it.seriesId }, priceDay)
                .associateBy { it.seriesId }

        val comparison = PriceComparison(priceDay, change, isNewDayChange, ::takeSeriesId)
        for (line in lines) {
            val price = line.item
            val storedPrice = storedPrices[price.key]
            val storedPoint = storedPrice?.let { storedPoints[it.seriesId] }
            if (price.key.cardId !in presentCardIds) {
                tally.refuse(line.refuse(LineErrorCode.UNKNOWN_CARD, "There is no such card"))
                continue
            }
            hasGoodLine = true
            if (storedPrice == null) {
                comparison.add(price)
            } else {
                comparison.compare(price, storedPrice, storedPoint)
            }
            count(price, storedPoint, tally)
        }
        priceStore.savePrices(comparison, priceDay)
    }

    private fun count(
        price: DeliveredPrice,
        storedPoint: StoredPoint?,
        tally: DeliveryTally,
    ) {
        when (storedPoint?.amounts) {
            price.amounts -> tally.unchanged++
            null -> tally.added++
            else -> tally.changed++
        }
        if (storedPoint?.amounts != price.amounts) {
            changed.add(price.key.cardId)
        }
    }

    private fun takeSeriesId(): Int {
        val seriesId = nextSeriesId ?: (priceStore.findHighestSeriesId() + 1)
        nextSeriesId = seriesId + 1
        return seriesId
    }
}
