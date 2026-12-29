package dk.frankbille.kortopia.server.price.statistics

import dk.frankbille.kortopia.server.price.PriceSourceId
import dk.frankbille.kortopia.server.price.PriceSourceRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionOperations
import java.time.Clock

/** Works out one day at a time. */
@Service
class PriceDayCalculationService(
    private val priceDayWorkRepository: PriceDayWorkRepository,
    private val priceDayTotalRepository: PriceDayTotalRepository,
    private val priceJumpRepository: PriceJumpRepository,
    private val priceStatisticsRepository: PriceStatisticsRepository,
    private val priceSourceRepository: PriceSourceRepository,
    private val transaction: TransactionOperations,
    private val clock: Clock,
) {

    /** Holds nobody up while it adds up. */
    fun calculate(marks: PriceDayMarks) {
        val sourceIds = priceSourceRepository.findAllByOrderByIdSourceAscIdCurrencyAsc().map { it.id }
        val totals = mutableListOf<PriceDayTotal>()
        val jumps = mutableListOf<PriceJump>()
        for (sourceId in sourceIds) {
            // All days before this one are right already, or are marked and will have this one done again.
            val dayBefore = priceDayTotalRepository.findDayBefore(sourceId.source, sourceId.currency, marks.day)
            totals += priceStatisticsRepository.calculateTotals(sourceId, marks.day, dayBefore)
            if (dayBefore != null) {
                jumps += priceStatisticsRepository.findJumps(sourceId, marks.day, dayBefore)
            }
        }
        transaction.executeWithoutResult { save(marks, sourceIds, totals, jumps) }
    }

    private fun save(
        marks: PriceDayMarks,
        sourceIds: List<PriceSourceId>,
        totals: List<PriceDayTotal>,
        jumps: List<PriceJump>,
    ) {
        priceDayWorkRepository.lock(marks.day)
        val marksNow = priceDayWorkRepository.findMarks(marks.day)
        // Something changed while it was worked out, and this may have some of it. The day is still marked, so it is
        // done again.
        if (marksNow == null || marksNow.marks != marks.marks) {
            return
        }
        val sumsBefore = priceDayTotalRepository.findSums(marks.day)
        priceDayTotalRepository.deleteDay(marks.day)
        priceDayTotalRepository.saveAll(totals)
        priceJumpRepository.deleteDay(marks.day)
        priceJumpRepository.saveAll(jumps)
        priceDayWorkRepository.finish(marks.day, clock.millis())
        if (marksNow.isNextDayToFollow || sumsBefore != totals.map(::PriceDaySum).toSet()) {
            sourceIds
                .mapNotNull { findDayToFollow(it, marks.day) }
                .distinct()
                .sorted()
                .forEach(priceDayWorkRepository::markAgain)
        }
    }

    /** The day that is compared with [day]. One that isn't worked out yet isn't found, and needn't be. */
    private fun findDayToFollow(
        sourceId: PriceSourceId,
        day: Int,
    ): Int? = priceDayTotalRepository.findDayAfter(sourceId.source, sourceId.currency, day)
}
