package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.card.Card
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

interface CardRowRepository : Repository<Card, String> {

    /** Also those that are removed. In no order. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.StoredCardRow(
            card.id, card.setId, card.body, card.details, card.smallImage, card.largeImage, card.updatedAt,
            card.isRemoved, cardSet.body
        )
        FROM Card card JOIN CardSet cardSet ON cardSet.id = card.setId
        WHERE card.id IN :cardIds
        """,
    )
    fun findCards(cardIds: Collection<String>): List<StoredCardRow>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.StoredPriceNow(
            series.cardId, series.version, series.source, series.currency, series.day, series.market, series.low,
            priceSource.day - series.day
        )
        FROM PriceSeries series
        JOIN PriceSource priceSource
            ON priceSource.id.source = series.source AND priceSource.id.currency = series.currency
        WHERE series.cardId IN :cardIds
        ORDER BY series.cardId, series.version, series.source, series.currency
        """,
    )
    fun findPrices(cardIds: Collection<String>): List<StoredPriceNow>
}
