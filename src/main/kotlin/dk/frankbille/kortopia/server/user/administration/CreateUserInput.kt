package dk.frankbille.kortopia.server.user.administration

data class CreateUserInput(
    val username: String,
    val email: String?,
    val password: String?,
    val administrator: Boolean = false,
) {

    override fun toString() = "CreateUserInput"
}
