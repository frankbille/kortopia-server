package dk.frankbille.kortopia.server.card.index

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

private const val CARD_WITH_ENTRY =
    """
    SELECT new dk.frankbille.kortopia.server.card.index.CardWithEntry(
        card.id, card.body, entry.names, entry.keys, entry.number
    )
    FROM Card card LEFT JOIN CardIndexEntry entry ON entry.cardId = card.id
    """

interface CardIndexRepository : JpaRepository<CardIndexEntry, String> {

    @Query("$CARD_WITH_ENTRY WHERE card.id > :afterId ORDER BY card.id")
    fun findCardsAfter(
        afterId: String,
        limit: Limit,
    ): List<CardWithEntry>

    @Query("$CARD_WITH_ENTRY WHERE anyOf(card.id, :cardIds)")
    fun findCards(cardIds: Array<String>): List<CardWithEntry>
}
