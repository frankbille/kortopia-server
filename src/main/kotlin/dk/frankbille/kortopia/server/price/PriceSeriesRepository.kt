package dk.frankbille.kortopia.server.price

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface PriceSeriesRepository : JpaRepository<PriceSeries, Int> {

    /** The first after a position that had changed by [lastRevision]. */
    @Query(
        """
        SELECT series
        FROM PriceSeries series
        WHERE series.revision >= :revision AND series.revision <= :lastRevision
            AND (series.revision > :revision OR series.id > :afterId)
            AND (:isAnyLanguage = TRUE OR series.language IN :languages)
        ORDER BY series.revision, series.id
        """,
    )
    fun findChanges(
        revision: Long,
        afterId: Int,
        lastRevision: Long,
        isAnyLanguage: Boolean,
        languages: Collection<String>,
        limit: Limit,
    ): List<PriceSeries>

    @Query(
        """
        SELECT series
        FROM Card card JOIN PriceSeries series ON series.cardId = card.id
        WHERE card.id IN :cardIds AND card.isRemoved = FALSE
        ORDER BY series.cardId, series.version, series.source, series.currency
        """,
    )
    fun findOfCards(cardIds: Collection<String>): List<PriceSeries>

    @Query(
        """
        SELECT series
        FROM Card card JOIN PriceSeries series ON series.cardId = card.id
        WHERE card.setId = :setId AND card.isRemoved = FALSE
        ORDER BY series.cardId, series.version, series.source, series.currency
        """,
    )
    fun findOfSet(setId: String): List<PriceSeries>
}
