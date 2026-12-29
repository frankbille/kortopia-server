package dk.frankbille.kortopia.server.signin

import dk.frankbille.kortopia.server.account.AccountResponse

/** `Session` in the contract. */
data class BegunSessionResponse(
    val key: String,
    val expiresAt: Long,
    val user: AccountResponse,
) {

    constructor(session: BegunSession) : this(
        key = session.sessionKey.key,
        expiresAt = session.sessionKey.expiresAt,
        user = AccountResponse(session.account),
    )

    override fun toString() = "BegunSessionResponse"
}
