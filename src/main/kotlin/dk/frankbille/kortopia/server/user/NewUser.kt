package dk.frankbille.kortopia.server.user

data class NewUser(
    val username: String,
    val email: String? = null,
    /** Without one, the user signs in with a provider. */
    val password: String? = null,
    val isAdministrator: Boolean = false,
    /** Only when an administrator wrote the email: a provider's verified email may then be matched with it. */
    val isEmailTrusted: Boolean = false,
) {

    override fun toString() = "NewUser"
}
