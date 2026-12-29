package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Chart
import dk.frankbille.kortopia.server.backoffice.PriceDay

/** What all cards cost, now and over time. */
data class ValueHistory(
    /** The last day that isn't only a part. */
    val last: PriceDay,
    /** Some prices have come on a later day. */
    val isLastOlderThanNewest: Boolean,
    val currency: String,
    val periods: List<PeriodRow>,
    val valueChart: Chart?,
    val countChart: Chart?,
    /** Newest first. */
    val numbers: List<PriceDay>,
)
