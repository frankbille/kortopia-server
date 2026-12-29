package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.user.User

/** What the page of a user says about how they sign in, and since when. */
data class SignInFacts(
    val userId: String,
    val hasPassword: Boolean,
    val createdAt: Long,
) {

    constructor(user: User) : this(
        userId = user.id,
        hasPassword = user.hasPassword,
        createdAt = user.createdAt,
    )
}
