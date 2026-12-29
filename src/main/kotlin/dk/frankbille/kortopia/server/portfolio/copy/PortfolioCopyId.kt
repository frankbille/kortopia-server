package dk.frankbille.kortopia.server.portfolio.copy

import java.io.Serializable

data class PortfolioCopyId(
    val userId: String = "",
    val id: String = "",
) : Serializable
