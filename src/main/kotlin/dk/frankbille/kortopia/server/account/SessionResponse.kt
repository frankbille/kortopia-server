package dk.frankbille.kortopia.server.account

import dk.frankbille.kortopia.server.session.SessionInfo

data class SessionResponse(
    val id: String,
    val device: String,
    val signedInAt: Long,
    val lastUsedAt: Long,
    val expiresAt: Long,
    /** Is it the one that asks? */
    val current: Boolean,
) {

    constructor(session: SessionInfo, currentSessionId: String) : this(
        id = session.id,
        device = session.device,
        signedInAt = session.signedInAt,
        lastUsedAt = session.lastUsedAt,
        expiresAt = session.expiresAt,
        current = session.id == currentSessionId,
    )
}
