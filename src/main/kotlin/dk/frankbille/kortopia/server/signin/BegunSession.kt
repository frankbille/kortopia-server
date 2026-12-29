package dk.frankbille.kortopia.server.signin

import dk.frankbille.kortopia.server.account.Account
import dk.frankbille.kortopia.server.session.SessionKey

class BegunSession(
    val sessionKey: SessionKey,
    val account: Account,
)
