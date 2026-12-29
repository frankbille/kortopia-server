package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.key.Secret

/** A session's refresh token, opened with the key that a phone just showed. */
class OpenedToken(
    val sessionId: String,
    val provider: String,
    val issuer: String,
    val subject: String,
    val identityId: String,
    val confirmedAt: Long,
    /** As it is in the database: whoever changes it says which one they mean. */
    val sealedToken: String,
    val tokenKey: ByteArray,
    val token: Secret,
)
