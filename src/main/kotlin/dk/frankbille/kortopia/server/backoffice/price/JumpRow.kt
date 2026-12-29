package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.Origin

/**
 * A price that looks like a fault. [cameBackOn] is the day it came back, and [isBack] says that it is itself the way
 * back from an earlier one.
 */
data class JumpRow(
    val card: PricedCard,
    val origin: Origin,
    val dayBefore: Long,
    val before: Long,
    val isOfferBefore: Boolean,
    val day: Long,
    val after: Long,
    val isOffer: Boolean,
    val now: Long?,
    val cameBackOn: Long?,
    val isBack: Boolean,
) {

    val isRise
        get() = after > before
}
