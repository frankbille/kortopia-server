package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.key.Secret

/** Who somebody is, according to a provider that has been asked. */
data class ProviderPerson(
    /** The provider's name in the settings. */
    val provider: String,
    val issuer: String,
    /** The provider's id for the person. */
    val subject: String,
    val email: String?,
    val isEmailVerified: Boolean,
    val name: String?,
    /** May they use the app? Null when no group decides that. */
    val isInUsersGroup: Boolean? = null,
    /** What the provider can be asked with later. Only when a group decides, and only for the app. */
    val refreshToken: Secret? = null,
    /** Null when the provider couldn't say. That is no reason to forget the one we know of. */
    val picture: ProfilePicture? = null,
)
