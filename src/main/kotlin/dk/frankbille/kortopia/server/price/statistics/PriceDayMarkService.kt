package dk.frankbille.kortopia.server.price.statistics

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional

/**
 * Whoever changes prices marks the day in the same transaction, and calls [PriceDayService.wake] afterwards. The day is
 * then worked out from all its prices, and never by adding to what was there. So it doesn't matter in which order days
 * come, or how often. Neither a delivery nor the app waits for it.
 */
@Service
class PriceDayMarkService(
    private val priceDayWorkRepository: PriceDayWorkRepository,
    private val priceStatisticsRepository: PriceStatisticsRepository,
) {

    /** The prices of [day] are others. */
    @Transactional(propagation = MANDATORY)
    fun markDay(day: Int) = priceDayWorkRepository.mark(day)

    /** These cards were removed or came back, so all days they have prices for are others. */
    @Transactional(propagation = MANDATORY)
    fun markDaysOfCards(cardIds: Collection<String>) {
        if (cardIds.isNotEmpty()) {
            priceStatisticsRepository.markDaysOfCards(cardIds)
        }
    }

    /** Such as all of them the first time. */
    @Transactional
    fun markForgottenDays() = priceStatisticsRepository.markForgottenDays()

    /** Takes the oldest results once more: all of them in [rounds] times. */
    @Transactional
    fun markOldestDays(rounds: Int) {
        val days = priceDayWorkRepository.count().toInt()
        priceDayWorkRepository.markOldest(most = (days + rounds - 1) / rounds)
    }
}
