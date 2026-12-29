package dk.frankbille.kortopia.server.price

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class PriceSourceId(
    val source: String,
    val currency: String,
) : Serializable
