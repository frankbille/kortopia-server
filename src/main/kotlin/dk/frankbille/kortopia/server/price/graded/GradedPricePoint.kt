package dk.frankbille.kortopia.server.price.graded

import dk.frankbille.kortopia.server.price.PricePointId
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** What a [GradedPriceSeries] was on a day. */
@Entity
@Table(name = "graded_price_point")
class GradedPricePoint(
    @EmbeddedId
    val id: PricePointId,
    val market: Int?,
    val low: Int?,
)
