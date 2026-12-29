package dk.frankbille.kortopia.server.session

data class SessionInfo(
    val id: String,
    val device: String,
    val signedInAt: Long,
    val lastUsedAt: Long,
    /** With the days that a provider's group gives. */
    val expiresAt: Long,
)
