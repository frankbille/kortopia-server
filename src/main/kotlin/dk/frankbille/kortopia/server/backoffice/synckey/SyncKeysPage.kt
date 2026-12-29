package dk.frankbille.kortopia.server.backoffice.synckey

data class SyncKeysPage(
    val syncKeys: List<SyncKeyRow>,
    /** The id of the next key: a page that is sent twice, as when it is loaded again, makes one key. */
    val nextSyncKeyId: String,
    val notice: String?,
    val now: Long,
)
