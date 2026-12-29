package dk.frankbille.kortopia.server.user

import java.io.Serializable

data class PastIdentityId(
    val userId: String = "",
    val issuer: String = "",
    val subject: String = "",
) : Serializable
