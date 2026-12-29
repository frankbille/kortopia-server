package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.price.PricePoint
import dk.frankbille.kortopia.server.price.PricePointId
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/*
 * Two days of prices side by side. `price_point` is never gone through: each day is read over its index, and the other
 * by series.
 */

/** The series of one source, of cards that aren't removed, with a price on both days. */
private const val BOTH_DAYS = """
    FROM PricePoint earlier
    JOIN PricePoint later
        ON later.id.seriesId = earlier.id.seriesId AND earlier.id.day = :dayBefore AND later.id.day = :day
    JOIN PriceSeries series ON series.id = later.id.seriesId
    JOIN Card card ON card.id = series.cardId
    WHERE series.source = :source AND series.currency = :currency AND card.isRemoved = FALSE
        AND (:isAnyLanguage = TRUE OR series.language = :language)
"""

private const val MOVE = """
    SELECT new dk.frankbille.kortopia.server.backoffice.price.FoundMove(
        series.cardId, series.version, earlier.market, later.market
    )
"""

private const val RISES = "$MOVE $BOTH_DAYS AND later.market > earlier.market AND later.market >= :atLeast"
private const val FALLS = "$MOVE $BOTH_DAYS AND earlier.market > later.market AND earlier.market >= :atLeast"

interface PriceMoveRepository : Repository<PricePoint, PricePointId> {

    @Query("$RISES ORDER BY later.market - earlier.market DESC, later.market DESC, series.id")
    fun findRisesByAmount(
        dayBefore: Int,
        day: Int,
        source: String,
        currency: String,
        isAnyLanguage: Boolean,
        language: String,
        atLeast: Int,
        limit: Limit,
    ): List<FoundMove>

    /** From nothing, no percent can be said: those come first. */
    @Query(
        """
        $RISES
        ORDER BY CAST(later.market AS Double) / CASE WHEN earlier.market = 0 THEN 0.01 ELSE earlier.market END DESC,
            later.market DESC, series.id
        """,
    )
    fun findRisesByPercent(
        dayBefore: Int,
        day: Int,
        source: String,
        currency: String,
        isAnyLanguage: Boolean,
        language: String,
        atLeast: Int,
        limit: Limit,
    ): List<FoundMove>

    @Query("$FALLS ORDER BY earlier.market - later.market DESC, earlier.market DESC, series.id")
    fun findFallsByAmount(
        dayBefore: Int,
        day: Int,
        source: String,
        currency: String,
        isAnyLanguage: Boolean,
        language: String,
        atLeast: Int,
        limit: Limit,
    ): List<FoundMove>

    @Query("$FALLS ORDER BY CAST(later.market AS Double) / earlier.market, earlier.market DESC, series.id")
    fun findFallsByPercent(
        dayBefore: Int,
        day: Int,
        source: String,
        currency: String,
        isAnyLanguage: Boolean,
        language: String,
        atLeast: Int,
        limit: Limit,
    ): List<FoundMove>

    /** For each of the earlier days, over what a card is worth as in the app. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.price.EarlierDaySum(
            earlier.id.day,
            SUM(COALESCE(later.market, later.low) - COALESCE(earlier.market, earlier.low))
        )
        FROM PricePoint later
        JOIN PricePoint earlier ON earlier.id.seriesId = later.id.seriesId
        JOIN PriceSeries series ON series.id = later.id.seriesId
        JOIN Card card ON card.id = series.cardId
        WHERE later.id.day = :day AND earlier.id.day IN :earlierDays
            AND series.source = :source AND series.currency = :currency AND card.isRemoved = FALSE
            AND (:isAnyLanguage = TRUE OR series.language = :language)
        GROUP BY earlier.id.day
        """,
    )
    fun sumChangesSince(
        day: Int,
        earlierDays: Collection<Int>,
        source: String,
        currency: String,
        isAnyLanguage: Boolean,
        language: String,
    ): List<EarlierDaySum>

    /** Read for those that are shown, so that the texts of the others aren't carried through the sorting. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.price.CardBodies(card.id, card.body, cardSet.body)
        FROM Card card JOIN CardSet cardSet ON cardSet.id = card.setId
        WHERE card.id IN :cardIds
        """,
    )
    fun findCardBodies(cardIds: Collection<String>): List<CardBodies>
}
