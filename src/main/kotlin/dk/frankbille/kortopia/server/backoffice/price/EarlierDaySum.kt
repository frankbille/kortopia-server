package dk.frankbille.kortopia.server.backoffice.price

/** What the prices that were also there on [day] became dearer since, all together. */
data class EarlierDaySum(
    val day: Int,
    val fromPrices: Long?,
)
