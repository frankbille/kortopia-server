package dk.frankbille.kortopia.server.backoffice.synckey

import dk.frankbille.kortopia.server.synckey.SyncKey
import dk.frankbille.kortopia.server.web.safeText

private const val LONGEST_NAME = 100

data class SyncKeyRow(
    val id: String,
    val name: String,
    val createdAt: Long,
    val lastUsedAt: Long?,
) {

    constructor(syncKey: SyncKey) : this(
        id = syncKey.id,
        name = safeText(syncKey.name, LONGEST_NAME).ifEmpty { "(no name)" },
        createdAt = syncKey.createdAt,
        lastUsedAt = syncKey.lastUsedAt,
    )
}
