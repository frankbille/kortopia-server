package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.card.Card
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** Never as entities: a delivery has very many cards, and writes them past JPA. */
interface StoredCardRepository : Repository<Card, String> {

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.card.delivery.StoredCard(
            card.id, card.setId, card.position, card.body, card.details, card.isRemoved
        )
        FROM Card card
        WHERE anyOf(card.id, :ids)
        """,
    )
    fun findCards(ids: Array<String>): List<StoredCard>
}
