package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.card.Card
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** Removed cards are here too: a phone can have scanned one before it was. */
interface ScannedCardRepository : Repository<Card, String> {

    @Query("SELECT card.id FROM Card card WHERE anyOf(card.id, :ids)")
    fun findKnownIds(ids: Array<String>): Set<String>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.scan.ScannedCard(card.id, card.body, card.smallImage, card.largeImage)
        FROM Card card
        WHERE anyOf(card.id, :ids)
        """,
    )
    fun findCards(ids: Array<String>): List<ScannedCard>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.scan.CardPrint(fingerprint.cardId, fingerprint.content)
        FROM CardFingerprint fingerprint
        WHERE fingerprint.method = :method AND anyOf(fingerprint.cardId, :ids) AND fingerprint.amount > 0
        """,
    )
    fun findPrints(
        method: String,
        ids: Array<String>,
    ): List<CardPrint>
}
