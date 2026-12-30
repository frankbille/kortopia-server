package dk.frankbille.kortopia.server.user

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface IdentityRepository : JpaRepository<Identity, String> {

    fun findByUserIdOrderByCreatedAtAsc(userId: String): List<Identity>

    fun findByIssuerAndSubject(
        issuer: String,
        subject: String,
    ): Identity?

    fun existsByUserIdAndIssuer(
        userId: String,
        issuer: String,
    ): Boolean

    fun existsByIssuerAndHasRefreshTokenTrue(issuer: String): Boolean

    fun existsByUserIdAndHasRefreshTokenTrueAndIssuerIn(
        userId: String,
        issuers: Collection<String>,
    ): Boolean

    /**
     * When the user last signed in at one of the [issuers], or 0. Null when none of them knows the user, and for an
     * administrator with a password.
     */
    @Query(
        """
        SELECT MAX(COALESCE(identity.confirmedAt, 0)) FROM Identity identity JOIN User user ON user.id = identity.userId
        WHERE user.id = :userId AND identity.issuer IN :issuers AND NOT $IS_ADMINISTRATOR_WITH_PASSWORD
        """,
    )
    fun findLastConfirmation(
        userId: String,
        issuers: Collection<String>,
    ): Long?

    @Modifying
    @Query("UPDATE Identity identity SET identity.hasRefreshToken = :hasRefreshToken WHERE identity.id = :id")
    fun updateHasRefreshToken(
        id: String,
        hasRefreshToken: Boolean,
    )

    @Modifying
    @Query(
        """
        UPDATE Identity identity SET identity.confirmedAt = :confirmedAt
        WHERE identity.issuer = :issuer AND identity.subject = :subject
        """,
    )
    fun updateConfirmedAt(
        issuer: String,
        subject: String,
        confirmedAt: Long?,
    )

    @Modifying
    @Query(
        """
        UPDATE Identity identity SET identity.picture = :picture
        WHERE identity.issuer = :issuer AND identity.subject = :subject
        """,
    )
    fun updatePicture(
        issuer: String,
        subject: String,
        picture: String?,
    )

    /** Unless they have signed in there since. */
    @Modifying
    @Query(
        """
        UPDATE Identity identity SET identity.confirmedAt = NULL
        WHERE identity.id = :id AND identity.confirmedAt <= :lastConfirmedAt
        """,
    )
    fun clearConfirmation(
        id: String,
        lastConfirmedAt: Long,
    )

    @Modifying
    @Query("DELETE FROM Identity identity WHERE identity.id = :id")
    fun deleteIdentity(id: String)

    @Modifying
    @Query("DELETE FROM Identity identity WHERE identity.userId = :userId")
    fun deleteIdentitiesOf(userId: String)
}
