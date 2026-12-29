package dk.frankbille.kortopia.server.price.delivery

import dk.frankbille.kortopia.server.price.PriceSeries
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** Never as entities: a delivery can have 500,000 prices, and writes them past JPA. */
interface StoredPriceRepository : Repository<PriceSeries, Int> {

    @Query("SELECT COALESCE(MAX(series.id), 0) FROM PriceSeries series")
    fun findHighestSeriesId(): Int

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.price.delivery.StoredPrice(
            series.id, series.cardId, series.version, series.day, series.market, series.low, series.revision
        )
        FROM PriceSeries series
        WHERE anyOf(series.cardId, :cardIds) AND series.source = :source AND series.currency = :currency
        """,
    )
    fun findPrices(
        cardIds: Array<String>,
        source: String,
        currency: String,
    ): List<StoredPrice>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.price.delivery.StoredPoint(
            point.id.seriesId, point.market, point.low
        )
        FROM PricePoint point
        WHERE anyOf(point.id.seriesId, :seriesIds) AND point.id.day = :day
        """,
    )
    fun findPoints(
        seriesIds: Array<Int>,
        day: Int,
    ): List<StoredPoint>
}
