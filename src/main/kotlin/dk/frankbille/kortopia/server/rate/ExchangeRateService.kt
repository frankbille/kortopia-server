package dk.frankbille.kortopia.server.rate

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.LocalDate
import java.util.TreeMap

/** The exchange rates we have, a row for each day. */
@Service
class ExchangeRateService(
    private val exchangeRatesRepository: ExchangeRatesRepository,
    private val objectMapper: ObjectMapper,
) {

    fun findLatest(): ExchangeRates? = exchangeRatesRepository.findFirstByOrderByDayDesc()

    /** The oldest first. Without [from] or [to] there is no limit at that end. */
    fun findBetween(
        from: LocalDate?,
        to: LocalDate?,
    ): List<ExchangeRates> {
        if (from != null && to != null && from > to) {
            throw InvalidInputException("'from' is after 'to'")
        }
        return exchangeRatesRepository.findByDayBetweenOrderByDayAsc(
            from = from?.toEpochDay()?.toInt() ?: Int.MIN_VALUE,
            to = to?.toEpochDay()?.toInt() ?: Int.MAX_VALUE,
        )
    }

    /** The last [count] days, the oldest first. */
    fun findLast(count: Int): List<DailyRates> =
        exchangeRatesRepository
            .findAllByOrderByDayDesc(Limit.of(count))
            .reversed()
            .map(::readDailyRates)

    /** All of them or none. */
    @Transactional
    fun save(days: List<DailyRates>) {
        for (day in days) {
            exchangeRatesRepository.insertOrReplace(day.day.toEpochDay().toInt(), writeJson(day))
        }
    }

    private fun readDailyRates(exchangeRates: ExchangeRates): DailyRates {
        val rates =
            objectMapper
                .readTree(exchangeRates.rates)
                .properties()
                .associateTo(TreeMap()) { (currency, rate) -> currency to rate.asString().toBigDecimal() }
        return DailyRates(exchangeRates.date, rates)
    }

    /** By hand, so that a number is written just as the source has it. The currencies are three letters and in order. */
    private fun writeJson(day: DailyRates): String =
        day.rates.entries.joinToString(",", "{", "}") { (currency, rate) -> "\"$currency\":${rate.toPlainString()}" }
}
