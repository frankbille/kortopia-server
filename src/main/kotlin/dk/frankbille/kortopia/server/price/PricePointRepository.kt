package dk.frankbille.kortopia.server.price

import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

interface PricePointRepository : Repository<PricePoint, PricePointId> {

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.price.HistoricPrice(
            series.version, series.source, series.currency, point.id.day, point.market, point.low
        )
        FROM PriceSeries series JOIN PricePoint point ON point.id.seriesId = series.id
        WHERE series.cardId = :cardId AND point.id.day >= :firstDay AND point.id.day <= :lastDay
        ORDER BY series.version, series.source, series.currency, point.id.day
        """,
    )
    fun findHistory(
        cardId: String,
        firstDay: Int,
        lastDay: Int,
    ): List<HistoricPrice>
}
