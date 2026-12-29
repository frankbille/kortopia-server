package dk.frankbille.kortopia.server.image

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface CardImageRepository : JpaRepository<CardImage, CardImageId> {

    fun findByIdCardIdIn(cardIds: Collection<String>): List<CardImage>

    @Query(
        """
        SELECT image
        FROM CardImage image JOIN Card card ON card.id = image.id.cardId
        WHERE image.id = :id AND (:isRemovedToo = TRUE OR card.isRemoved = FALSE)
        """,
    )
    fun findImage(
        id: CardImageId,
        isRemovedToo: Boolean,
    ): CardImage?

    @Query(
        """
        SELECT image
        FROM CardImage image
        WHERE image.id.cardId >= :cardId AND (image.id.cardId > :cardId OR image.id.size > :size)
        ORDER BY image.id.cardId, image.id.size
        """,
    )
    fun findAfter(
        cardId: String,
        size: String,
        limit: Limit,
    ): List<CardImage>

    @Query("SELECT DISTINCT image.sha256 FROM CardImage image WHERE image.sha256 IN :checksums")
    fun findUsedFiles(checksums: Collection<String>): Set<String>

    /** Tells the cards which pictures they have now, and the phones that those cards changed. */
    @Modifying
    @Query(
        """
        UPDATE Card card
        SET card.smallImage = (
                SELECT image.sha256 FROM CardImage image WHERE image.id.cardId = card.id AND image.id.size = 'small'
            ),
            card.largeImage = (
                SELECT image.sha256 FROM CardImage image WHERE image.id.cardId = card.id AND image.id.size = 'large'
            ),
            card.revision = :revision,
            card.updatedAt = :updatedAt
        WHERE card.id IN :cardIds
        """,
    )
    fun updateCards(
        cardIds: Collection<String>,
        revision: Long,
        updatedAt: Long,
    )
}
