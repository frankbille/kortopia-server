package dk.frankbille.kortopia.server.portfolio.change

import java.io.Serializable

data class PortfolioChangeId(
    val userId: String = "",
    val id: String = "",
) : Serializable
