package dk.frankbille.kortopia.server.user.administration

/** Only what isn't null is changed. */
data class ChangeUserInput(
    /** Empty takes it away. */
    val email: String? = null,
    val password: String? = null,
    val administrator: Boolean? = null,
    val disabled: Boolean? = null,
) {

    override fun toString() = "ChangeUserInput"
}
