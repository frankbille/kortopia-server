package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.price.PriceSeries
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/**
 * The prices of some series over time. Each query finds the points of one series at a time over the primary key
 * `(series_id, day)`, and never goes through `price_point`.
 */
interface SeriesPriceRepository : Repository<PriceSeries, Int> {

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.DatedSeries(
            series.id, series.cardId, series.version, series.source, series.currency,
            (
                SELECT point.id.day FROM PricePoint point
                WHERE point.id.seriesId = series.id
                ORDER BY point.id.day
                LIMIT 1
            )
        )
        FROM PriceSeries series
        WHERE series.cardId IN :cardIds
        """,
    )
    fun findSeries(cardIds: Collection<String>): List<DatedSeries>

    /** The price on [day], which can be from any time before that. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.SeriesPoint(
            series.id, series.day,
            (
                SELECT point.market FROM PricePoint point
                WHERE point.id.seriesId = series.id AND point.id.day <= :day
                ORDER BY point.id.day DESC
                LIMIT 1
            ),
            (
                SELECT point.low FROM PricePoint point
                WHERE point.id.seriesId = series.id AND point.id.day <= :day
                ORDER BY point.id.day DESC
                LIMIT 1
            )
        )
        FROM PriceSeries series
        WHERE series.id IN :seriesIds
        """,
    )
    fun findPricesOn(
        seriesIds: Collection<Int>,
        day: Int,
    ): List<SeriesPoint>

    /**
     * The points after [dayBefore] and before [endDay]. There are never [mostDays] of them for a series: the LIMIT is
     * there to make the database look up each series by itself, however many there are.
     */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.SeriesPoint(
            series.id, found.day, found.market, found.low
        )
        FROM PriceSeries series
            JOIN LATERAL (
                SELECT point.id.day AS day, point.market AS market, point.low AS low
                FROM PricePoint point
                WHERE point.id.seriesId = series.id AND point.id.day > :dayBefore AND point.id.day < :endDay
                ORDER BY point.id.day
                LIMIT :mostDays
            ) found
        WHERE series.id IN :seriesIds
        """,
    )
    fun findPricesBetween(
        seriesIds: Collection<Int>,
        dayBefore: Int,
        endDay: Int,
        mostDays: Int,
    ): List<SeriesPoint>
}
