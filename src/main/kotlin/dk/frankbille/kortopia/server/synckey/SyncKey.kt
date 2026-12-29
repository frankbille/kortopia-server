package dk.frankbille.kortopia.server.synckey

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** A key for the program that delivers. It belongs to no user, and is only good for `/ingest`. */
@Entity
@Table(name = "sync_key")
class SyncKey(
    @Id
    private val id: String,
    val name: String,
    /** The key itself is only shown once, and stored nowhere. */
    val keyHash: String,
    val createdAt: Long,
    val lastUsedAt: Long? = null,
) : AssignedIdEntity<String>() {

    override fun getId(): String = id
}
