package dk.frankbille.kortopia.server.provider

import java.net.URI

class SignInStart(
    /** Where the browser goes: to the provider. */
    val address: URI,
    /** For a cookie, so that we can see that it is the same browser that comes back. */
    val browser: String,
)
