package dk.frankbille.kortopia.contract.provider

/** Somebody with an account at the [PretendProvider]. */
data class PretendPerson(
    val subject: String,
    val name: String,
    val email: String? = null,
    val isEmailVerified: Boolean = true,
    /** Null: the provider says nothing about groups. */
    val groups: List<String>? = null,
    /** The address of their picture. Null: the provider says nothing about one. */
    val picture: String? = null,
) {

    fun claims(): Map<String, Any> =
        buildMap {
            put("sub", subject)
            put("preferred_username", name)
            if (email != null) {
                put("email", email)
                put("email_verified", isEmailVerified)
            }
            if (groups != null) {
                put("groups", groups)
            }
            if (picture != null) {
                put("picture", picture)
            }
        }
}
