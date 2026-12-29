package dk.frankbille.kortopia.server.provider

/** A sign-in that has begun: where the browser is sent, and the cookie it got. */
class BegunSignIn(
    val authorize: String,
    val cookie: String,
)
