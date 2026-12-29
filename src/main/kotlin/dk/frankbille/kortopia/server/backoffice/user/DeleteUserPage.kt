package dk.frankbille.kortopia.server.backoffice.user

data class DeleteUserPage(
    val about: AboutUser,
    /** Whether a group at a provider decides who may use the server. */
    val isGroupDeciding: Boolean,
    val isSignUpOpen: Boolean,
    /** The name that was written isn't the user's. */
    val isWrongName: Boolean,
)
