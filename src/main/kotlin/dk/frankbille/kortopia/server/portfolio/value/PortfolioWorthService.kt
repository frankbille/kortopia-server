package dk.frankbille.kortopia.server.portfolio.value

import org.springframework.stereotype.Service

@Service
class PortfolioWorthService(
    private val portfolioHoldingRepository: PortfolioHoldingRepository,
) {

    /**
     * With the latest prices, as the app shows it, for each source and currency: the last day of the history ends with
     * the newest delivery, and what the user did since isn't in it.
     */
    fun calculateValuesNow(userId: String): List<ValueNow> {
        val values = LinkedHashMap<PriceOrigin, ValueNow>()
        for (held in portfolioHoldingRepository.findHeldPrices(userId)) {
            val origin = PriceOrigin(held.source, held.currency)
            val before = values.getOrPut(origin) { ValueNow(held.source, held.currency, 0, 0) }
            val worth = calculateWorth(held.market, held.low, findShare(held.condition, held.gradingCompany))
            if (worth != null) {
                values[origin] =
                    before.copy(
                        value = before.value + worth * held.copies,
                        priced = before.priced + held.copies,
                    )
            }
        }
        return values.values.toList()
    }
}
