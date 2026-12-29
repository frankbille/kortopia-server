package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineErrorCode
import dk.frankbille.kortopia.server.delivery.LineHandler
import dk.frankbille.kortopia.server.delivery.ReadLine
import dk.frankbille.kortopia.server.delivery.StrictJson
import dk.frankbille.kortopia.server.delivery.checkCatalogId
import dk.frankbille.kortopia.server.delivery.checkVersion
import dk.frankbille.kortopia.server.delivery.findCatalogId
import dk.frankbille.kortopia.server.delivery.requireInLine
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.price.PriceAmounts
import tools.jackson.databind.node.ObjectNode

private const val HIGHEST_AMOUNT = 2_000_000_000

/** Writes the prices of one delivery, and remembers what was new. */
class PriceLineHandler(
    private val priceDay: PriceDay,
    private val storedPriceService: StoredPriceService,
    private val priceFollowUpService: PriceFollowUpService,
) : LineHandler<DeliveredPrice> {

    override val feedName = FeedName.PRICES

    /** Has it a price for a card that is there? */
    private var hasGoodLine = false

    /** With a price that is new or another. */
    private val changedCardIds = HashSet<String>()

    /** The first day without prices until now, if this delivery is newer than all before it. */
    private var firstNewDay: Int? = null

    /** Safe inside the feed's lock, as nobody else can add a series meanwhile. */
    private var nextSeriesId: Int? = null

    override fun findItemId(line: ObjectNode): String? = line.findCatalogId("card")

    override fun getUniqueKey(item: DeliveredPrice): String = "${item.key.cardId}\u0000${item.key.version}"

    override fun read(line: ObjectNode): DeliveredPrice {
        val price = StrictJson.convertLine(line, PriceLine::class)
        val cardId = checkCatalogId(price.card)
        requireInLine(price.version != null) { "'version' is missing" }
        for (amount in listOf(price.market, price.low)) {
            requireInLine(amount == null || amount in 0..HIGHEST_AMOUNT) {
                "An amount is from 0 to 2000000000, in hundredths"
            }
        }
        return DeliveredPrice(
            key = PriceKey(cardId, checkVersion(price.version)),
            amounts = PriceAmounts(price.market?.toInt(), price.low?.toInt()),
        )
    }

    override fun save(
        lines: List<ReadLine<DeliveredPrice>>,
        change: Change,
        tally: DeliveryTally,
    ) {
        val cardIds = lines.map { it.item.key.cardId }.distinct()
        val presentCardIds = storedPriceService.findPresentCardIds(cardIds)
        val storedPrices =
            storedPriceService
                .findPrices(cardIds, priceDay)
                .associateBy { it.key }
        val storedPoints =
            storedPriceService
                .findPoints(storedPrices.values.map { it.seriesId }, priceDay)
                .associateBy { it.seriesId }

        val comparison = PriceComparison(priceDay, change, ::takeSeriesId)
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
        storedPriceService.savePrices(comparison, priceDay)
    }

    override fun finish() {
        if (hasGoodLine) {
            firstNewDay = priceFollowUpService.updateSource(priceDay)
        }
        if (changedCardIds.isNotEmpty()) {
            priceFollowUpService.markPriceDay(priceDay)
        }
        // Last, because a phone that sends its portfolio has to wait from here on until this is saved.
        markValues()
    }

    /** The portfolios that have to be worked out again. */
    fun markValues() = priceFollowUpService.markValues(firstNewDay, changedCardIds, priceDay)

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
            changedCardIds.add(price.key.cardId)
        }
    }

    private fun takeSeriesId(): Int {
        val seriesId = nextSeriesId ?: (storedPriceService.findHighestSeriesId() + 1)
        nextSeriesId = seriesId + 1
        return seriesId
    }
}
