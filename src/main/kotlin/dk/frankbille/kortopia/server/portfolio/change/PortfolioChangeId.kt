package dk.frankbille.kortopia.server.portfolio.change

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class PortfolioChangeId(
    val userId: String,
    /** Made by the phone. */
    val id: String,
) : Serializable
