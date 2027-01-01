package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.price.graded.GradedPriceSeries
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** As [SeriesPriceRepository], for the prices of graded cards. */
interface GradedSeriesRepository : Repository<GradedPriceSeries, Int> {

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.DatedGradedSeries(
            series.id, series.cardId, series.version, series.company, series.grade, series.source, series.currency,
            (
                SELECT point.id.day FROM GradedPricePoint point
                WHERE point.id.seriesId = series.id
                ORDER BY point.id.day
                LIMIT 1
            )
        )
        FROM GradedPriceSeries series
        WHERE anyOf(series.cardId, :cardIds)
        """,
    )
    fun findSeries(cardIds: Array<String>): List<DatedGradedSeries>

    /** The price on [day], which can be from any time before that. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.SeriesPoint(
            series.id, series.day,
            (
                SELECT point.market FROM GradedPricePoint point
                WHERE point.id.seriesId = series.id AND point.id.day <= :day
                ORDER BY point.id.day DESC
                LIMIT 1
            ),
            (
                SELECT point.low FROM GradedPricePoint point
                WHERE point.id.seriesId = series.id AND point.id.day <= :day
                ORDER BY point.id.day DESC
                LIMIT 1
            )
        )
        FROM GradedPriceSeries series
        WHERE anyOf(series.id, :seriesIds)
        """,
    )
    fun findPricesOn(
        seriesIds: Array<Int>,
        day: Int,
    ): List<SeriesPoint>

    /** The points after [dayBefore] and before [endDay]. [mostDays] is there for the same as in the other one. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.portfolio.value.SeriesPoint(
            series.id, found.day, found.market, found.low
        )
        FROM GradedPriceSeries series
            JOIN LATERAL (
                SELECT point.id.day AS day, point.market AS market, point.low AS low
                FROM GradedPricePoint point
                WHERE point.id.seriesId = series.id AND point.id.day > :dayBefore AND point.id.day < :endDay
                ORDER BY point.id.day
                LIMIT :mostDays
            ) found
        WHERE anyOf(series.id, :seriesIds)
        """,
    )
    fun findPricesBetween(
        seriesIds: Array<Int>,
        dayBefore: Int,
        endDay: Int,
        mostDays: Int,
    ): List<SeriesPoint>
}
