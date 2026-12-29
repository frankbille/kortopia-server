package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueMarkService
import dk.frankbille.kortopia.server.price.PriceSource
import dk.frankbille.kortopia.server.price.PriceSourceId
import dk.frankbille.kortopia.server.price.PriceSourceRepository
import dk.frankbille.kortopia.server.price.statistics.PriceDayMarkService
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional

/** What else is another when there are new prices. */
@Service
class PriceFollowUpService(
    private val priceSourceRepository: PriceSourceRepository,
    private val priceDayMarkService: PriceDayMarkService,
    private val portfolioValueMarkService: PortfolioValueMarkService,
) {

    /** The first day without prices until now, if [priceDay] is newer than all before it. */
    @Transactional(propagation = MANDATORY)
    fun updateSource(priceDay: PriceDay): Int? {
        val sourceId = PriceSourceId(priceDay.source, priceDay.currency)
        val priceSource = priceSourceRepository.findByIdOrNull(sourceId)
        if (priceSource == null) {
            priceSourceRepository.save(PriceSource(sourceId, priceDay.epochDay))
            return priceDay.epochDay
        }
        if (priceSource.day >= priceDay.epochDay) {
            return null
        }
        val firstNewDay = priceSource.day + 1
        priceSource.day = priceDay.epochDay
        return firstNewDay
    }

    @Transactional(propagation = MANDATORY)
    fun markPriceDay(priceDay: PriceDay) = priceDayMarkService.markDay(priceDay.epochDay)

    @Transactional
    fun markValues(
        firstNewDay: Int?,
        changedCardIds: Set<String>,
        priceDay: PriceDay,
    ) {
        if (firstNewDay != null) {
            portfolioValueMarkService.markNewDay(firstNewDay)
        } else if (changedCardIds.isNotEmpty()) {
            portfolioValueMarkService.markCards(changedCardIds, priceDay.epochDay)
        }
    }
}
