package dk.frankbille.kortopia.server.price

import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** What a series was on a day. */
@Entity
@Table(name = "price_point")
class PricePoint(
    @EmbeddedId
    val id: PricePointId,
    val market: Int?,
    val low: Int?,
)
