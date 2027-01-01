package dk.frankbille.kortopia.server.price.graded.delivery

import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.price.delivery.PriceBatchRepository
import dk.frankbille.kortopia.server.price.delivery.PriceComparison
import dk.frankbille.kortopia.server.price.delivery.PriceDay
import dk.frankbille.kortopia.server.price.delivery.PriceStore
import dk.frankbille.kortopia.server.price.delivery.StoredPoint
import dk.frankbille.kortopia.server.price.delivery.StoredPrice
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional

/** The prices for companies and grades that are there already. */
@Service
@Transactional(propagation = MANDATORY)
class StoredGradedPriceService(
    private val cardRepository: CardRepository,
    private val storedGradedPriceRepository: StoredGradedPriceRepository,
    private val priceBatchRepository: PriceBatchRepository,
) : PriceStore {

    override fun findPresentCardIds(cardIds: Collection<String>): Set<String> =
        cardRepository.findPresentIds(cardIds.toTypedArray())

    override fun findPrices(
        cardIds: Collection<String>,
        priceDay: PriceDay,
    ): List<StoredPrice> =
        storedGradedPriceRepository.findPrices(cardIds.toTypedArray(), priceDay.source, priceDay.currency)

    override fun findPoints(
        seriesIds: Collection<Int>,
        priceDay: PriceDay,
    ): List<StoredPoint> = storedGradedPriceRepository.findPoints(seriesIds.toTypedArray(), priceDay.epochDay)

    override fun findHighestSeriesId(): Int = storedGradedPriceRepository.findHighestSeriesId()

    override fun savePrices(
        comparison: PriceComparison,
        priceDay: PriceDay,
    ) {
        priceBatchRepository.saveLatestGradedPrices(comparison.latestPrices, priceDay)
        priceBatchRepository.saveGradedPoints(comparison.points, priceDay)
    }
}
