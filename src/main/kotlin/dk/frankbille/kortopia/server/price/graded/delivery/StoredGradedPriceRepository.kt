package dk.frankbille.kortopia.server.price.graded.delivery

import dk.frankbille.kortopia.server.price.delivery.StoredPoint
import dk.frankbille.kortopia.server.price.delivery.StoredPrice
import dk.frankbille.kortopia.server.price.graded.GradedPriceSeries
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** Never as entities, as for ordinary prices. */
interface StoredGradedPriceRepository : Repository<GradedPriceSeries, Int> {

    @Query("SELECT COALESCE(MAX(series.id), 0) FROM GradedPriceSeries series")
    fun findHighestSeriesId(): Int

    /** Of all companies and grades. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.price.delivery.StoredPrice(
            series.id, series.cardId, series.version, series.company, series.grade,
            series.day, series.market, series.low, series.revision
        )
        FROM GradedPriceSeries series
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
        FROM GradedPricePoint point
        WHERE anyOf(point.id.seriesId, :seriesIds) AND point.id.day = :day
        """,
    )
    fun findPoints(
        seriesIds: Array<Int>,
        day: Int,
    ): List<StoredPoint>
}
