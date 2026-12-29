package dk.frankbille.kortopia.server.price.statistics

import dk.frankbille.kortopia.server.fixture.prices

data class StoredTotal(
    val day: String,
    val language: String,
    val prices: Long,
    val value: Long,
    val dayBefore: String?,
    val compared: Long,
    val rose: Long,
    val fell: Long,
    val fromPrices: Long,
)
