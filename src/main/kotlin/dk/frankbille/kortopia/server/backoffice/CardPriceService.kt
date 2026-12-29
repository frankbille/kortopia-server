package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.price.PricePointRepository
import dk.frankbille.kortopia.server.price.PriceSourceRepository
import org.springframework.stereotype.Service

/** What the page about a single card reads of its prices. */
@Service
class CardPriceService(
    private val pricePointRepository: PricePointRepository,
    private val priceSourceRepository: PriceSourceRepository,
) {

    /** All days of a card's prices from [firstDay], by version. */
    fun findHistory(
        cardId: String,
        firstDay: Long,
    ): List<CardPriceSeries> =
        pricePointRepository
            .findHistory(cardId, firstDay.toInt(), Int.MAX_VALUE)
            .groupBy { SeriesKey(it.version, Origin(it.source, it.currency)) }
            .map { (key, prices) ->
                CardPriceSeries(
                    version = key.version,
                    origin = key.origin,
                    points = prices.map { PricePoint(it.day.toLong(), it.market?.toLong(), it.low?.toLong()) },
                )
            }

    /** Of each source. */
    fun findNewestDays(): Map<Origin, Long> =
        priceSourceRepository
            .findAllByOrderByIdSourceAscIdCurrencyAsc()
            .associate { Origin(it.id.source, it.id.currency) to it.day.toLong() }

    private data class SeriesKey(
        val version: String,
        val origin: Origin,
    )
}
