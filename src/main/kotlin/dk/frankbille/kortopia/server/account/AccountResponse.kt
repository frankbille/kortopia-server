package dk.frankbille.kortopia.server.account

/** `Me` in the contract. */
data class AccountResponse(
    val id: String,
    val username: String,
    val email: String?,
    val administrator: Boolean,
    val hasPassword: Boolean,
    val identities: List<IdentityResponse>,
    val picture: String?,
) {

    constructor(account: Account) : this(
        id = account.user.id,
        username = account.user.username,
        email = account.user.email,
        administrator = account.user.isAdministrator,
        hasPassword = account.user.hasPassword,
        identities = account.identities.map(::IdentityResponse),
        picture = account.picture,
    )
}
