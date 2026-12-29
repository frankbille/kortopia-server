package dk.frankbille.kortopia.server.session

/** What each request needs to know, in one question to the database. */
data class UsableSession(
    val sessionId: String,
    val userId: String,
    val isAdministrator: Boolean,
    val signedInAt: Long,
    val lastUsedAt: Long,
    val keyHash: String,
    val askProviderAt: Long?,
)
