package dk.frankbille.kortopia.server.price.graded.delivery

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
import dk.frankbille.kortopia.server.portfolio.grading.GradingCompany
import dk.frankbille.kortopia.server.price.delivery.DeliveredPrice
import dk.frankbille.kortopia.server.price.delivery.PriceDay
import dk.frankbille.kortopia.server.price.delivery.PriceFollowUpService
import dk.frankbille.kortopia.server.price.delivery.PriceGrade
import dk.frankbille.kortopia.server.price.delivery.PriceKey
import dk.frankbille.kortopia.server.price.delivery.PriceSaver
import dk.frankbille.kortopia.server.price.delivery.checkAmounts
import tools.jackson.databind.node.ObjectNode

/** Writes the prices for companies and grades of one delivery, and remembers what was new. */
class GradedPriceLineHandler(
    private val priceDay: PriceDay,
    storedGradedPriceService: StoredGradedPriceService,
    private val priceFollowUpService: PriceFollowUpService,
) : LineHandler<DeliveredPrice> {

    override val feedName = FeedName.GRADED_PRICES

    /** The app shows the day, so phones hear of a new one too. */
    private val priceSaver = PriceSaver(priceDay, storedGradedPriceService, isNewDayChange = true)

    override fun findItemId(line: ObjectNode): String? = line.findCatalogId("card")

    override fun getUniqueKey(item: DeliveredPrice): String =
        with(item.key) { "$cardId\u0000$version\u0000${grade?.company}\u0000${grade?.grade}" }

    override fun read(line: ObjectNode): DeliveredPrice {
        val price = StrictJson.convertLine(line, GradedPriceLine::class)
        val cardId = checkCatalogId(price.card)
        requireInLine(price.version != null) { "'version' is missing" }
        return DeliveredPrice(
            key = PriceKey(cardId, checkVersion(price.version), checkGrade(price.company, price.grade)),
            amounts = checkAmounts(price.market, price.low),
        )
    }

    override fun save(
        lines: List<ReadLine<DeliveredPrice>>,
        change: Change,
        tally: DeliveryTally,
    ) = priceSaver.save(lines, change, tally)

    // Last, because a phone that sends its portfolio has to wait from here on until this is saved.
    override fun finish() = markValues()

    /** The portfolios that have these cards have to be worked out again. There is no new day for everybody. */
    fun markValues() = priceFollowUpService.markValues(null, priceSaver.changedCardIds, priceDay)

    private fun checkGrade(
        code: String?,
        grade: String?,
    ): PriceGrade {
        requireInLine(code != null) { "'company' is missing" }
        val company = GradingCompany.find(code)
        requireInLine(company != null) {
            "'company' must be one of ${GradingCompany.entries.joinToString { it.code }}"
        }
        requireInLine(grade != null) { "'grade' is missing" }
        requireInLine(company.hasGrade(grade)) { "'grade' isn't one that ${company.title} gives" }
        return PriceGrade(company.code, grade)
    }
}
