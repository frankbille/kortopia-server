package dk.frankbille.kortopia.server.fingerprint

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** Never as entities: a phone gets very many. */
interface CardFingerprintRepository : Repository<CardFingerprint, CardFingerprintId> {

    /** The first after a position that had changed by [lastRevision]. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.fingerprint.ChangedFingerprint(
            fingerprint.revision, fingerprint.cardId, fingerprint.content
        )
        FROM CardFingerprint fingerprint
        WHERE fingerprint.method = :method
            AND fingerprint.revision >= :revision AND fingerprint.revision <= :lastRevision
            AND (fingerprint.revision > :revision OR fingerprint.cardId > :afterId)
            AND (:isWithRemoved = TRUE OR fingerprint.amount > 0)
            AND (:isAnyLanguage = TRUE OR fingerprint.language IN :languages)
        ORDER BY fingerprint.revision, fingerprint.cardId
        """,
    )
    fun findChanges(
        method: String,
        revision: Long,
        afterId: String,
        lastRevision: Long,
        isWithRemoved: Boolean,
        isAnyLanguage: Boolean,
        languages: Collection<String>,
        limit: Limit,
    ): List<ChangedFingerprint>
}
