package dk.frankbille.kortopia.server.pricedelivery

import dk.frankbille.kortopia.server.price.PriceAmounts

/** A checked line. */
data class DeliveredPrice(
    val key: PriceKey,
    val amounts: PriceAmounts,
)
