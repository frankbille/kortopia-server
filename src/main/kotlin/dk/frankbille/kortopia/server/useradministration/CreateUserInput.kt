package dk.frankbille.kortopia.server.useradministration

data class CreateUserInput(
    val username: String,
    val email: String?,
    val password: String?,
    val administrator: Boolean = false,
) {

    override fun toString() = "CreateUserInput"
}
