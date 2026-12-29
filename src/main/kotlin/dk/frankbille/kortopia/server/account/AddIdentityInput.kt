package dk.frankbille.kortopia.server.account

data class AddIdentityInput(
    val code: String,
    val verifier: String,
    val password: String?,
) {

    override fun toString() = "AddIdentityInput"
}
