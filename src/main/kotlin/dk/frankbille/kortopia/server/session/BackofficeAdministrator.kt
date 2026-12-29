package dk.frankbille.kortopia.server.session

/** Who is signed in to the backoffice. They may have a user too, but don't need one. */
data class BackofficeAdministrator(
    override val sessionId: String,
    val name: String,
    val issuer: String,
    val subject: String,
) : ActingAdministrator
