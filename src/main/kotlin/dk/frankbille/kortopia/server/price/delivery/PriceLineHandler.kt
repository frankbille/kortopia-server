package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineHandler
import dk.frankbille.kortopia.server.delivery.ReadLine
import dk.frankbille.kortopia.server.delivery.StrictJson
import dk.frankbille.kortopia.server.delivery.checkCatalogId
import dk.frankbille.kortopia.server.delivery.checkVersion
import dk.frankbille.kortopia.server.delivery.findCatalogId
import dk.frankbille.kortopia.server.delivery.requireInLine
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.feed.FeedName
import tools.jackson.databind.node.ObjectNode

/** Writes the prices of one delivery, and remembers what was new. */
class PriceLineHandler(
    private val priceDay: PriceDay,
    storedPriceService: StoredPriceService,
    private val priceFollowUpService: PriceFollowUpService,
) : LineHandler<DeliveredPrice> {

    override val feedName = FeedName.PRICES

    private val priceSaver = PriceSaver(priceDay, storedPriceService, isNewDayChange = false)

    /** The first day without prices until now, if this delivery is newer than all before it. */
    private var firstNewDay: Int? = null

    override fun findItemId(line: ObjectNode): String? = line.findCatalogId("card")

    override fun getUniqueKey(item: DeliveredPrice): String = "${item.key.cardId}\u0000${item.key.version}"

    override fun read(line: ObjectNode): DeliveredPrice {
        val price = StrictJson.convertLine(line, PriceLine::class)
        val cardId = checkCatalogId(price.card)
        requireInLine(price.version != null) { "'version' is missing" }
        return DeliveredPrice(
            key = PriceKey(cardId, checkVersion(price.version)),
            amounts = checkAmounts(price.market, price.low),
        )
    }

    override fun save(
        lines: List<ReadLine<DeliveredPrice>>,
        change: Change,
        tally: DeliveryTally,
    ) = priceSaver.save(lines, change, tally)

    override fun finish() {
        if (priceSaver.hasGoodLine) {
            firstNewDay = priceFollowUpService.updateSource(priceDay)
        }
        if (priceSaver.changedCardIds.isNotEmpty()) {
            priceFollowUpService.markPriceDay(priceDay)
        }
        // Last, because a phone that sends its portfolio has to wait from here on until this is saved.
        markValues()
    }

    /** The portfolios that have to be worked out again. */
    fun markValues() = priceFollowUpService.markValues(firstNewDay, priceSaver.changedCardIds, priceDay)
}
