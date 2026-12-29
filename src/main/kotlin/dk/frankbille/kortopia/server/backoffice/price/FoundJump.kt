package dk.frankbille.kortopia.server.backoffice.price

/** A jump with its series. [latest] is what the series is worth now. */
data class FoundJump(
    val seriesId: Int,
    val cardId: String,
    val version: String,
    val source: String,
    val currency: String,
    val dayBefore: Int,
    val amountBefore: Int,
    val isOfferBefore: Boolean,
    val day: Int,
    val amount: Int,
    val isOffer: Boolean,
    val latest: Int?,
)
