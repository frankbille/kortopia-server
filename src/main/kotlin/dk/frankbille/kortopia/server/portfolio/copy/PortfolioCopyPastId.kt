package dk.frankbille.kortopia.server.portfolio.copy

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class PortfolioCopyPastId(
    val userId: String,
    val copyId: String,
    val untilAt: Long,
) : Serializable
