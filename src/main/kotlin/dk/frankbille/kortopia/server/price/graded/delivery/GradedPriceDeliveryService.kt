package dk.frankbille.kortopia.server.price.graded.delivery

import dk.frankbille.kortopia.server.delivery.DeliveredContent
import dk.frankbille.kortopia.server.delivery.DeliveryKind
import dk.frankbille.kortopia.server.delivery.DeliveryResult
import dk.frankbille.kortopia.server.delivery.DeliveryRules
import dk.frankbille.kortopia.server.delivery.DeliveryService
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueService
import dk.frankbille.kortopia.server.price.delivery.PriceDay
import dk.frankbille.kortopia.server.price.delivery.PriceFollowUpService
import dk.frankbille.kortopia.server.synckey.Deliverer
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.LocalDate

@Service
class GradedPriceDeliveryService(
    private val deliveryService: DeliveryService,
    private val storedGradedPriceService: StoredGradedPriceService,
    private val priceFollowUpService: PriceFollowUpService,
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
        deliveryService.receive(DeliveryKind.GRADED_PRICES, deliverer) { delivery ->
            val priceDay = PriceDay.check(source, currency, day, today = LocalDate.now(clock))
            delivery.about = priceDay.toString()
            val handler =
                GradedPriceLineHandler(
                    priceDay = priceDay,
                    storedGradedPriceService = storedGradedPriceService,
                    priceFollowUpService = priceFollowUpService,
                )
            val result = deliveryService.saveLines(delivery, content, DeliveryRules(isStrict), handler)
            if (result.isSaved) {
                // Once more, as for ordinary prices: see PriceDeliveryService.
                handler.markValues()
                portfolioValueService.wake()
            }
            result
        }
}
