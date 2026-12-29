package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.session.SessionInfo
import dk.frankbille.kortopia.server.web.safeText

private const val LONGEST_DEVICE_NAME = 100

data class DeviceRow(
    val sessionId: String,
    val name: String,
    val signedInAt: Long,
    val usedAt: Long,
) {

    constructor(session: SessionInfo) : this(
        sessionId = session.id,
        name = safeText(session.device, LONGEST_DEVICE_NAME),
        signedInAt = session.signedInAt,
        usedAt = session.lastUsedAt,
    )
}
