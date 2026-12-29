package dk.frankbille.kortopia.server.backoffice.user

/** An administrator of the backoffice who has no user here. */
data class OutsiderRow(
    val name: String,
    val signedInAt: Long,
)
