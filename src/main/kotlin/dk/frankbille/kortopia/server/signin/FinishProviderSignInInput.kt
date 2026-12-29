package dk.frankbille.kortopia.server.signin

data class FinishProviderSignInInput(
    val code: String,
    val verifier: String,
    val device: String,
) {

    override fun toString() = "FinishProviderSignInInput"
}
