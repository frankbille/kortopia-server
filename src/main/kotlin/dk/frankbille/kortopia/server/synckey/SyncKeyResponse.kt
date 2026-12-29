package dk.frankbille.kortopia.server.synckey

data class SyncKeyResponse(
    val id: String,
    val name: String,
    val createdAt: Long,
    val lastUsedAt: Long?,
) {

    constructor(syncKey: SyncKey) : this(
        id = syncKey.id,
        name = syncKey.name,
        createdAt = syncKey.createdAt,
        lastUsedAt = syncKey.lastUsedAt,
    )
}
