package dk.frankbille.kortopia.server.scan

/** Two cards, where it doesn't matter which is which. */
@ConsistentCopyVisibility
data class CardPair private constructor(
    val firstId: String,
    val secondId: String,
) {

    companion object {

        fun of(
            cardId: String,
            otherId: String,
        ): CardPair = CardPair(minOf(cardId, otherId), maxOf(cardId, otherId))
    }
}
