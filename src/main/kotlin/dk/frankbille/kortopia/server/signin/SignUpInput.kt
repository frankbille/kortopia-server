package dk.frankbille.kortopia.server.signin

data class SignUpInput(
    val username: String,
    val email: String?,
    val password: String,
    val device: String,
) {

    override fun toString() = "SignUpInput"
}
