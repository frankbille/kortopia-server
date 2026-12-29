package dk.frankbille.kortopia.server.price.statistics

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class PriceDayTotalId(
    val source: String,
    val currency: String,
    /** Counted from 1970. */
    val day: Int,
    val language: String,
) : Serializable
