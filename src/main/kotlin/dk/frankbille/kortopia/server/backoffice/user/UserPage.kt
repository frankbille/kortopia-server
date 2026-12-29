package dk.frankbille.kortopia.server.backoffice.user

data class UserPage(
    val about: AboutUser,
    /** How they can sign in, in words. */
    val ways: String,
    val devices: List<DeviceRow>,
    val notice: String?,
)
