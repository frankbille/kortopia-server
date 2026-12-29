package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.card.CardRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional

/** The prices that are there already, for a delivery that compares its own with them. */
@Service
@Transactional(propagation = MANDATORY)
class StoredPriceService(
    private val cardRepository: CardRepository,
    private val storedPriceRepository: StoredPriceRepository,
    private val priceBatchRepository: PriceBatchRepository,
) {

    fun findPresentCardIds(cardIds: Collection<String>): Set<String> =
        cardRepository.findPresentIds(cardIds.toTypedArray())

    fun findPrices(
        cardIds: Collection<String>,
        priceDay: PriceDay,
    ): List<StoredPrice> = storedPriceRepository.findPrices(cardIds.toTypedArray(), priceDay.source, priceDay.currency)

    fun findPoints(
        seriesIds: Collection<Int>,
        priceDay: PriceDay,
    ): List<StoredPoint> = storedPriceRepository.findPoints(seriesIds.toTypedArray(), priceDay.epochDay)

    fun findHighestSeriesId(): Int = storedPriceRepository.findHighestSeriesId()

    fun savePrices(
        comparison: PriceComparison,
        priceDay: PriceDay,
    ) {
        priceBatchRepository.saveLatestPrices(comparison.latestPrices, priceDay)
        priceBatchRepository.savePoints(comparison.points, priceDay)
    }
}
