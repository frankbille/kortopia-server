package dk.frankbille.kortopia.server.price.statistics

import dk.frankbille.kortopia.server.fixture.card

data class StoredJump(
    val day: String,
    val card: String,
    val dayBefore: String,
    val before: Long,
    val offerBefore: Boolean,
    val amount: Long,
    val offer: Boolean,
)
