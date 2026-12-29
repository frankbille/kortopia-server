package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.delivery.DeliveredContent
import dk.frankbille.kortopia.server.delivery.DeliveryKind
import dk.frankbille.kortopia.server.delivery.DeliveryResult
import dk.frankbille.kortopia.server.delivery.DeliveryRules
import dk.frankbille.kortopia.server.delivery.DeliveryService
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueService
import dk.frankbille.kortopia.server.price.statistics.PriceDayService
import dk.frankbille.kortopia.server.synckey.Deliverer
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.LocalDate

@Service
class PriceDeliveryService(
    private val deliveryService: DeliveryService,
    private val storedPriceService: StoredPriceService,
    private val priceFollowUpService: PriceFollowUpService,
    private val priceDayService: PriceDayService,
    private val portfolioValueService: PortfolioValueService,
    private val clock: Clock,
) {

    fun deliverPrices(
        deliverer: Deliverer,
        content: DeliveredContent,
        source: String,
        currency: String,
        day: String,
        isStrict: Boolean,
    ): DeliveryResult =
        deliveryService.receive(DeliveryKind.PRICES, deliverer) { delivery ->
            val priceDay = PriceDay.check(source, currency, day, today = LocalDate.now(clock))
            delivery.about = priceDay.toString()
            val handler =
                PriceLineHandler(
                    priceDay = priceDay,
                    storedPriceService = storedPriceService,
                    priceFollowUpService = priceFollowUpService,
                )
            val result = deliveryService.saveLines(delivery, content, DeliveryRules(isStrict), handler)
            if (result.isSaved) {
                // Once more, now that everybody can see the prices: a card that was being added meanwhile wasn't in any
                // portfolio before.
                handler.markValues()
                portfolioValueService.wake()
                priceDayService.wake()
            }
            result
        }
}
