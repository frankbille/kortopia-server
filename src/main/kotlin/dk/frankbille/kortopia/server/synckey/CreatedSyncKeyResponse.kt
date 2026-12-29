package dk.frankbille.kortopia.server.synckey

data class CreatedSyncKeyResponse(
    val id: String,
    val name: String,
    val key: String,
) {

    constructor(createdSyncKey: CreatedSyncKey) : this(
        id = createdSyncKey.id,
        name = createdSyncKey.name,
        key = createdSyncKey.key,
    )
}
