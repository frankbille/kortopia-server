package dk.frankbille.kortopia.server.price

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class PricePointId(
    val seriesId: Int,
    /** Counted from 1970. */
    val day: Int,
) : Serializable
