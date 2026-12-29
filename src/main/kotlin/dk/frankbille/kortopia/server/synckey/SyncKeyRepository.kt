package dk.frankbille.kortopia.server.synckey

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface SyncKeyRepository : JpaRepository<SyncKey, String> {

    fun findAllByOrderByCreatedAtAscIdAsc(): List<SyncKey>

    fun findByKeyHash(keyHash: String): SyncKey?

    @Modifying
    @Query("UPDATE SyncKey syncKey SET syncKey.lastUsedAt = :lastUsedAt WHERE syncKey.id = :id")
    fun updateLastUsedAt(
        id: String,
        lastUsedAt: Long,
    )
}
