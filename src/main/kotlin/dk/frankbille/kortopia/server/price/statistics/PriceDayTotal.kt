package dk.frankbille.kortopia.server.price.statistics

import dk.frankbille.kortopia.server.database.AssignedIdEntity
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table

/** What there was of prices on a day, and how they compare with [dayBefore], the last one there were any. */
@Entity
@Table(name = "price_day")
class PriceDayTotal(
    @EmbeddedId
    private val id: PriceDayTotalId,
    val dayBefore: Int?,
    val prices: Int,
    /** All of them together, in hundredths. */
    val value: Long,
    /** How many were there on both days. */
    val compared: Int,
    val rose: Int,
    val fell: Int,
    /** What those that were there on both days became dearer, all together. */
    val fromPrices: Long,
) : AssignedIdEntity<PriceDayTotalId>() {

    override fun getId(): PriceDayTotalId = id
}
