package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.HAS_HAD_PRICE
import dk.frankbille.kortopia.server.backoffice.HAS_NO_PICTURE
import dk.frankbille.kortopia.server.backoffice.HAS_PRICE_NOW
import dk.frankbille.kortopia.server.card.Card
import org.springframework.data.domain.Limit
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

private const val CARD_IDS = "SELECT card.id FROM Card card WHERE"
private const val IN_LANGUAGE = "AND (:isAnyLanguage = TRUE OR card.language = :language)"

private const val REMOVED = "card.isRemoved = TRUE $IN_LANGUAGE"

private const val WITHOUT_PICTURE =
    "card.isRemoved = FALSE AND $HAS_NO_PICTURE AND (:isAnySet = TRUE OR card.setId IN :setIds) $IN_LANGUAGE"

/** Those that lost their price stand out wherever they are. Others only in the sets that are asked for. */
private const val WITHOUT_PRICE =
    """
    card.isRemoved = FALSE AND NOT $HAS_PRICE_NOW
    AND (:isAnySet = TRUE OR card.setId IN :setIds OR $HAS_HAD_PRICE)
    $IN_LANGUAGE
    """

/** What changed last comes first, so a new card is on top. */
private const val NEWEST_FIRST = "ORDER BY card.updatedAt DESC, card.id"

/** For a list that is read some at a time, in the order of the ids. */
private const val AFTER_ID = "AND card.id > :afterId ORDER BY card.id"

/**
 * The lists of cards that lack something, or are removed. `setIds` are the sets to look in, when `isAnySet` isn't
 * said.
 */
interface MissingPageRepository : Repository<Card, String> {

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.missing.RemovedCount(card.language, COUNT(*))
        FROM Card card
        WHERE card.isRemoved = TRUE
        GROUP BY card.language
        """,
    )
    fun countRemoved(): List<RemovedCount>

    @Query("$CARD_IDS $REMOVED $NEWEST_FIRST")
    fun findRemovedIds(
        isAnyLanguage: Boolean,
        language: String,
        pageable: Pageable,
    ): List<String>

    @Query("$CARD_IDS $REMOVED $AFTER_ID")
    fun findRemovedIdsAfter(
        isAnyLanguage: Boolean,
        language: String,
        afterId: String,
        limit: Limit,
    ): List<String>

    @Query("$CARD_IDS $WITHOUT_PICTURE $NEWEST_FIRST")
    fun findIdsWithoutPicture(
        isAnySet: Boolean,
        setIds: Collection<String>,
        isAnyLanguage: Boolean,
        language: String,
        pageable: Pageable,
    ): List<String>

    @Query("$CARD_IDS $WITHOUT_PICTURE $AFTER_ID")
    fun findIdsWithoutPictureAfter(
        isAnySet: Boolean,
        setIds: Collection<String>,
        isAnyLanguage: Boolean,
        language: String,
        afterId: String,
        limit: Limit,
    ): List<String>

    /** Those that lost their price come before all others. */
    @Query(
        """
        $CARD_IDS $WITHOUT_PRICE
        ORDER BY CASE WHEN $HAS_HAD_PRICE THEN 0 ELSE 1 END, card.updatedAt DESC, card.id
        """,
    )
    fun findIdsWithoutPrice(
        isAnySet: Boolean,
        setIds: Collection<String>,
        isAnyLanguage: Boolean,
        language: String,
        pageable: Pageable,
    ): List<String>

    @Query("$CARD_IDS $WITHOUT_PRICE $AFTER_ID")
    fun findIdsWithoutPriceAfter(
        isAnySet: Boolean,
        setIds: Collection<String>,
        isAnyLanguage: Boolean,
        language: String,
        afterId: String,
        limit: Limit,
    ): List<String>

    /** It looks in the history, though only at the end of it, so only for a few cards. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.backoffice.missing.SeriesLastPriced(
            series.cardId,
            (
                SELECT point.id.day
                FROM PricePoint point
                WHERE point.id.seriesId = series.id AND (point.market IS NOT NULL OR point.low IS NOT NULL)
                ORDER BY point.id.day DESC
                LIMIT 1
            )
        )
        FROM PriceSeries series
        WHERE series.cardId IN :cardIds
        """,
    )
    fun findLastPriced(cardIds: Collection<String>): List<SeriesLastPriced>
}
