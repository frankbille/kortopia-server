package dk.frankbille.kortopia.server.account

data class ChangePasswordInput(
    val current: String?,
    val new: String,
) {

    override fun toString() = "ChangePasswordInput"
}
