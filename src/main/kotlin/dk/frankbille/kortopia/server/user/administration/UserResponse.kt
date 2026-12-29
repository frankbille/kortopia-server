package dk.frankbille.kortopia.server.user.administration

import dk.frankbille.kortopia.server.user.User

data class UserResponse(
    val id: String,
    val username: String,
    val email: String?,
    val administrator: Boolean,
    val disabled: Boolean,
    val hasPassword: Boolean,
    val createdAt: Long,
) {

    constructor(user: User) : this(
        id = user.id,
        username = user.username,
        email = user.email,
        administrator = user.isAdministrator,
        disabled = user.isDisabled,
        hasPassword = user.hasPassword,
        createdAt = user.createdAt,
    )
}
