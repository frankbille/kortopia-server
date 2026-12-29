package dk.frankbille.kortopia.server.account

data class DeleteAccountInput(
    val password: String?,
) {

    override fun toString() = "DeleteAccountInput"
}
