package dk.frankbille.kortopia.server.session

import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface KnownBackofficeAdministratorRepository :
    JpaRepository<KnownBackofficeAdministrator, KnownBackofficeAdministratorId> {

    @Query(
        """
        SELECT administrator FROM KnownBackofficeAdministrator administrator
        WHERE NOT EXISTS (
            SELECT 1 FROM Identity identity
            WHERE identity.issuer = administrator.issuer AND identity.subject = administrator.subject
        )
        ORDER BY administrator.name, administrator.signedInAt
        """,
    )
    fun findWithoutUser(limit: Limit): List<KnownBackofficeAdministrator>

    @Query(
        """
        SELECT DISTINCT identity.userId FROM Identity identity JOIN KnownBackofficeAdministrator administrator
        ON administrator.issuer = identity.issuer AND administrator.subject = identity.subject
        WHERE identity.userId IN :userIds
        """,
    )
    fun findUserIdsAmong(userIds: Collection<String>): Set<String>

    @Modifying
    @Query(
        """
        INSERT INTO KnownBackofficeAdministrator (issuer, subject, name, signedInAt)
        VALUES (:issuer, :subject, :name, :signedInAt)
        ON CONFLICT (issuer, subject) DO UPDATE SET name = excluded.name, signedInAt = excluded.signedInAt
        """,
    )
    fun saveSignIn(
        issuer: String,
        subject: String,
        name: String,
        signedInAt: Long,
    )

    @Modifying
    @Query(
        """
        DELETE FROM KnownBackofficeAdministrator administrator
        WHERE administrator.issuer = :issuer AND administrator.subject = :subject
        """,
    )
    fun deletePerson(
        issuer: String,
        subject: String,
    )

    @Modifying
    @Query("DELETE FROM KnownBackofficeAdministrator administrator WHERE administrator.signedInAt <= :signedInAt")
    fun deleteOlderThan(signedInAt: Long)
}
