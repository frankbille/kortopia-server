package dk.frankbille.kortopia.server.synckey

/** The only time the [key] itself can be seen: the server keeps its checksum. */
data class CreatedSyncKey(
    val id: String,
    val name: String,
    val key: String,
)
