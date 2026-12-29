package dk.frankbille.kortopia.server.portfolio.value

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class PortfolioValueId(
    val userId: String,
    val source: String,
    val currency: String,
    /** Counted from 1970. */
    val day: Int,
) : Serializable
