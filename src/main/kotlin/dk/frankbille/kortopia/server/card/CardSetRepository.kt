package dk.frankbille.kortopia.server.card

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface CardSetRepository : JpaRepository<CardSet, String> {

    fun findByIdAndIsRemovedFalse(id: String): CardSet?

    fun existsByIdAndIsRemovedFalse(id: String): Boolean

    /** With those that are removed, in the order of the id. */
    fun findByIdGreaterThanOrderById(
        id: String,
        limit: Limit,
    ): List<CardSet>

    @Query("SELECT cardSet.id FROM CardSet cardSet WHERE cardSet.id IN :ids AND cardSet.isRemoved = FALSE")
    fun findPresentIds(ids: Collection<String>): Set<String>

    /** The first after a position that had changed by [lastRevision]. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.card.CatalogChange(
            cardSet.revision, cardSet.id, cardSet.body, cardSet.isRemoved
        )
        FROM CardSet cardSet
        WHERE cardSet.revision >= :revision AND cardSet.revision <= :lastRevision
            AND (cardSet.revision > :revision OR cardSet.id > :afterId)
            AND (:isWithRemoved = TRUE OR cardSet.isRemoved = FALSE)
            AND (:isAnyLanguage = TRUE OR cardSet.language IN :languages)
        ORDER BY cardSet.revision, cardSet.id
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

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.card.ContentVersion(
            COALESCE(MAX(cardSet.revision), 0L), COUNT(*), COALESCE(MAX(cardSet.updatedAt), 0L)
        )
        FROM CardSet cardSet
        WHERE :isAnyLanguage = TRUE OR cardSet.language IN :languages
        """,
    )
    fun findVersion(
        isAnyLanguage: Boolean,
        languages: Collection<String>,
    ): ContentVersion

    @Query(
        """
        SELECT cardSet
        FROM CardSet cardSet
        WHERE cardSet.isRemoved = FALSE AND (:isAnyLanguage = TRUE OR cardSet.language IN :languages)
        """,
    )
    fun findPresent(
        isAnyLanguage: Boolean,
        languages: Collection<String>,
    ): List<CardSet>
}
