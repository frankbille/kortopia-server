package dk.frankbille.kortopia.server.price.statistics

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class PriceJumpId(
    /** Counted from 1970. */
    val day: Int,
    val seriesId: Int,
) : Serializable
