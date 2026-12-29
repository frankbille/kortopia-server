package dk.frankbille.kortopia.server.provider

import java.net.URI

class PreparedSignIn(
    val address: URI,
    val attempt: NewSignInAttempt,
)
