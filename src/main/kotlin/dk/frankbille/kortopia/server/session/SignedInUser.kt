package dk.frankbille.kortopia.server.session

/** Who is asking. What a controller gets with `@AuthenticationPrincipal`. */
data class SignedInUser(
    val userId: String,
    override val sessionId: String,
    val isAdministrator: Boolean,
    val signedInAt: Long,
    /** From when the provider is to be asked again. Null if there is nothing to ask it with. */
    val askProviderAt: Long? = null,
) : ActingAdministrator
