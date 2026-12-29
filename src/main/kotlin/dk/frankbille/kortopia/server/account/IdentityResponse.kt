package dk.frankbille.kortopia.server.account

import dk.frankbille.kortopia.server.user.Identity

data class IdentityResponse(
    val id: String,
    val provider: String,
    val email: String?,
) {

    constructor(identity: Identity) : this(identity.id, identity.provider, identity.email)
}
