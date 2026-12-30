package dk.frankbille.kortopia.server.fingerprint.delivery

import dk.frankbille.kortopia.server.fingerprint.CardFingerprint
import dk.frankbille.kortopia.server.fingerprint.CardFingerprintId
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.Repository

/** Never as entities, which would all stay in memory until a delivery is over. */
interface StoredFingerprintRepository : Repository<CardFingerprint, CardFingerprintId> {

    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.fingerprint.delivery.StoredFingerprint(
            fingerprint.cardId, fingerprint.amount, fingerprint.pictures, fingerprint.content
        )
        FROM CardFingerprint fingerprint
        WHERE fingerprint.method = :method AND anyOf(fingerprint.cardId, :cardIds)
        """,
    )
    fun findFingerprints(
        method: String,
        cardIds: Array<String>,
    ): List<StoredFingerprint>

    /** Those of a card take the place of what it had. */
    @Modifying
    @Query(
        """
        INSERT INTO CardFingerprint (method, cardId, language, amount, pictures, content, revision)
        VALUES (:method, :cardId, :language, :amount, :pictures, :content, :revision)
        ON CONFLICT (method, cardId) DO UPDATE
        SET amount = excluded.amount, pictures = excluded.pictures, content = excluded.content,
            revision = excluded.revision
        """,
    )
    fun save(
        method: String,
        cardId: String,
        language: String,
        amount: Int,
        pictures: String,
        content: ByteArray,
        revision: Long,
    )

    /** In the order of the id, without cards that no longer have any. */
    @Query(
        """
        SELECT new dk.frankbille.kortopia.server.fingerprint.delivery.DeliveredPicturesResponse(
            fingerprint.cardId, fingerprint.pictures
        )
        FROM CardFingerprint fingerprint
        WHERE fingerprint.method = :method AND fingerprint.cardId > :afterId AND fingerprint.amount > 0
        ORDER BY fingerprint.cardId
        """,
    )
    fun findPictures(
        method: String,
        afterId: String,
        limit: Limit,
    ): List<DeliveredPicturesResponse>
}
