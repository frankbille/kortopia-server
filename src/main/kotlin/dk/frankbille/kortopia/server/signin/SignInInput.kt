package dk.frankbille.kortopia.server.signin

data class SignInInput(
    /** A username or an email. */
    val login: String,
    val password: String,
    val device: String,
) {

    override fun toString() = "SignInInput"
}
