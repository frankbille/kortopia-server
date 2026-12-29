package dk.frankbille.kortopia.server.user

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface PastIdentityRepository : JpaRepository<PastIdentity, PastIdentityId> {

    @Modifying
    @Query(
        """
        INSERT INTO PastIdentity (userId, issuer, subject)
        SELECT identity.userId, identity.issuer, identity.subject FROM Identity identity WHERE identity.userId = :userId
        ON CONFLICT DO NOTHING
        """,
    )
    fun saveIdentitiesOf(userId: String)
}
