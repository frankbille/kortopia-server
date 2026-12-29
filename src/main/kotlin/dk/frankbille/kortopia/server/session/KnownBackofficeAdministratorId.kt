package dk.frankbille.kortopia.server.session

import java.io.Serializable

data class KnownBackofficeAdministratorId(
    val issuer: String = "",
    val subject: String = "",
) : Serializable
