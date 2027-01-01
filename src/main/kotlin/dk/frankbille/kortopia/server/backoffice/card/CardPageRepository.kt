package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.HAS_NO_PICTURE
import dk.frankbille.kortopia.server.backoffice.HAS_PRICE_NOW
import dk.frankbille.kortopia.server.card.Card
import dk.frankbille.kortopia.server.price.graded.GradedPriceSeries
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

private const val CARDS_OF_SET = "SELECT card.id FROM Card card WHERE card.setId = :setId AND card.isRemoved = FALSE"
private const val IN_SET_ORDER = "ORDER BY card.position, card.id"

interface CardPageRepository : Repository<Card, String> {

    @Query("$CARDS_OF_SET $IN_SET_ORDER")
    fun findCardIdsOfSet(
        setId: String,
        pageable: Pageable,
    ): List<String>

    @Query("$CARDS_OF_SET AND $HAS_NO_PICTURE $IN_SET_ORDER")
    fun findCardIdsWithoutPicture(
        setId: String,
        pageable: Pageable,
    ): List<String>

    @Query("$CARDS_OF_SET AND NOT $HAS_PRICE_NOW $IN_SET_ORDER")
    fun findCardIdsWithoutPrice(
        setId: String,
        pageable: Pageable,
    ): List<String>

    @Query("SELECT series FROM GradedPriceSeries series WHERE series.cardId = :cardId")
    fun findGradedPrices(cardId: String): List<GradedPriceSeries>

    /** The plain numbers from 1 to [highest] that a card of the set has, each once. */
    @Query(
        """
        SELECT DISTINCT entry.number
        FROM Card card JOIN CardIndexEntry entry ON entry.cardId = card.id
        WHERE card.setId = :setId AND card.isRemoved = FALSE AND entry.number >= 1 AND entry.number <= :highest
        ORDER BY entry.number
        """,
    )
    fun findNumbers(
        setId: String,
        highest: Int,
    ): List<Int>
}
