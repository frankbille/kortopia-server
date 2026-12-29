package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.portfolio.value.dayOf
import dk.frankbille.kortopia.server.price.PriceSourceRepository
import dk.frankbille.kortopia.server.price.statistics.PriceDayTotalRepository
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * What the pages read from `price_day`, which `price.statistics` keeps. It is a few rows for each day, so all of it is
 * read.
 */
@Service
class PriceTotalsService(
    private val priceSourceRepository: PriceSourceRepository,
    private val priceDayTotalRepository: PriceDayTotalRepository,
    private val clock: Clock,
) {

    fun findOrigins(): List<Origin> =
        priceSourceRepository
            .findAllByOrderByIdSourceAscIdCurrencyAsc()
            .map { Origin(it.id.source, it.id.currency) }

    fun findDays(
        origin: Origin,
        language: String? = null,
    ): PriceDays {
        val rows = HashMap<Long, HashMap<String, DayTotals>>()
        for (total in priceDayTotalRepository.findByIdSourceAndIdCurrency(origin.source, origin.currency)) {
            rows.getOrPut(total.id.day.toLong()) { HashMap() }[total.id.language] =
                DayTotals(
                    prices = total.prices.toLong(),
                    value = total.value,
                    before = total.dayBefore?.toLong(),
                    compared = total.compared.toLong(),
                    rose = total.rose.toLong(),
                    fell = total.fell.toLong(),
                    fromPrices = total.fromPrices,
                )
        }
        val languages =
            rows
                .values
                .flatMap { it.keys }
                .distinct()
                .sortedBy(Format::language)
        // Yesterday's prices are the newest until today's have come.
        val yesterday = dayOf(clock.millis()) - 1
        return PriceDays(origin, language, languages, PriceDayRule.judge(rows, language, yesterday))
    }

    /** What to say on the first page of the backoffice. */
    fun findProblems(): List<String> =
        findOrigins().mapNotNull { origin ->
            findDays(origin)
                .newest
                ?.takeIf { it.isPart }
                ?.let { day ->
                    "Only a part of the prices came from ${origin.source} (${origin.currency}) on " +
                        "${Format.day(day.day)}: ${day.tooFew.joinToString(", ") { it.text }}"
                }
        }
}
