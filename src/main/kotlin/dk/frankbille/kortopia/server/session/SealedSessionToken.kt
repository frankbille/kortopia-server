package dk.frankbille.kortopia.server.session

/** A session's refresh token as it is in the database, with whom it is about. */
data class SealedSessionToken(
    val provider: String,
    val confirmedAt: Long,
    val sealedToken: String,
    val sealedTokenKey: String?,
    val issuer: String,
    val subject: String,
    val identityId: String,
)
