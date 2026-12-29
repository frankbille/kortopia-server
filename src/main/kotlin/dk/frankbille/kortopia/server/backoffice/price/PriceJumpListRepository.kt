package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.price.statistics.PriceJump
import dk.frankbille.kortopia.server.price.statistics.PriceJumpId
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

interface PriceJumpListRepository : Repository<PriceJump, PriceJumpId> {

    @Query(
        """
        SELECT COUNT(*) FROM PriceJump jump JOIN PriceSeries series ON series.id = jump.id.seriesId
        WHERE jump.id.day >= :firstDay AND (:isAnyLanguage = TRUE OR series.language = :language)
        """,
    )
    fun countFrom(
        firstDay: Int,
        isAnyLanguage: Boolean,
        language: String,
    ): Long

    /** Newest first, then the highest price. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.price.FoundJump(
            series.id, series.cardId, series.version, series.source, series.currency,
            jump.dayBefore, jump.amountBefore, jump.isOfferBefore, jump.id.day, jump.amount, jump.isOffer,
            COALESCE(series.market, series.low)
        )
        FROM PriceJump jump JOIN PriceSeries series ON series.id = jump.id.seriesId
        WHERE jump.id.day >= :firstDay AND (:isAnyLanguage = TRUE OR series.language = :language)
        ORDER BY jump.id.day DESC,
            CASE WHEN jump.amount > jump.amountBefore THEN jump.amount ELSE jump.amountBefore END DESC,
            series.id
        """,
    )
    fun findFrom(
        firstDay: Int,
        isAnyLanguage: Boolean,
        language: String,
        pageable: Pageable,
    ): List<FoundJump>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.price.JumpAmounts(
            jump.id.seriesId, jump.id.day, jump.amountBefore, jump.amount
        )
        FROM PriceJump jump
        WHERE jump.id.seriesId IN :seriesIds
        ORDER BY jump.id.day
        """,
    )
    fun findOfSeries(seriesIds: Collection<Int>): List<JumpAmounts>
}
