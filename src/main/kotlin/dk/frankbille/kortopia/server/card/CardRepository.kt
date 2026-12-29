package dk.frankbille.kortopia.server.card

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface CardRepository : JpaRepository<Card, String> {

    fun findByIdAndIsRemovedFalse(id: String): Card?

    fun existsByIdAndIsRemovedFalse(id: String): Boolean

    /** With those that are removed, in the order of the id. */
    fun findByIdGreaterThanOrderById(
        id: String,
        limit: Limit,
    ): List<Card>

    @Query("SELECT card.id FROM Card card WHERE card.id IN :ids AND card.isRemoved = FALSE")
    fun findPresentIds(ids: Collection<String>): Set<String>

    @Query("SELECT DISTINCT card.setId FROM Card card WHERE card.setId IN :setIds AND card.isRemoved = FALSE")
    fun findSetIdsWithCards(setIds: Collection<String>): Set<String>

    /** The first after a position that had changed by [lastRevision]. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.card.CatalogChange(
            card.revision, card.id, card.body, card.isRemoved, card.smallImage, card.largeImage
        )
        FROM Card card
        WHERE card.revision >= :revision AND card.revision <= :lastRevision
            AND (card.revision > :revision OR card.id > :afterId)
            AND (:isWithRemoved = TRUE OR card.isRemoved = FALSE)
            AND (:isAnyLanguage = TRUE OR card.language IN :languages)
        ORDER BY card.revision, card.id
        """,
    )
    fun findChanges(
        revision: Long,
        afterId: String,
        lastRevision: Long,
        isWithRemoved: Boolean,
        isAnyLanguage: Boolean,
        languages: Collection<String>,
        limit: Limit,
    ): List<CatalogChange>

    /** With removed cards too. The count catches a card that has been moved to another set. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.card.ContentVersion(
            COALESCE(MAX(card.revision), 0L), COUNT(*), COALESCE(MAX(card.updatedAt), 0L)
        )
        FROM Card card
        WHERE card.setId = :setId
        """,
    )
    fun findVersionOfSet(setId: String): ContentVersion

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.card.CardContent(card.body, card.smallImage, card.largeImage)
        FROM Card card
        WHERE card.setId = :setId AND card.isRemoved = FALSE
        ORDER BY card.position, card.id
        """,
    )
    fun findContentOfSet(setId: String): List<CardContent>

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.card.CardContent(card.body, card.smallImage, card.largeImage)
        FROM Card card
        WHERE card.id IN :ids AND card.isRemoved = FALSE
        """,
    )
    fun findContent(ids: Collection<String>): List<CardContent>

    @Modifying
    @Query(
        """
        UPDATE Card card
        SET card.isRemoved = TRUE, card.revision = :revision, card.updatedAt = :updatedAt
        WHERE card.id IN :ids
        """,
    )
    fun remove(
        ids: Collection<String>,
        revision: Long,
        updatedAt: Long,
    )
}
