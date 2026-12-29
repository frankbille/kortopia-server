package dk.frankbille.kortopia.server.session

/** The only time the [key] itself is known here. */
class SessionKey(
    val key: String,
    val expiresAt: Long,
)
