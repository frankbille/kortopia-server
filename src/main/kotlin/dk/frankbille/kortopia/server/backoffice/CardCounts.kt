package dk.frankbille.kortopia.server.backoffice

/** What is counted for a set, and added up for a series or a language. */
data class CardCounts(
    val sets: Long = 0,
    /** Without those that are removed. */
    val cards: Long = 0,
    val pictures: Long = 0,
    val prices: Long = 0,
    /** Those that have no price now, and had one before. */
    val lost: Long = 0,
    /** The printed sizes of the sets that can be compared, and how many of those numbers there is a card for. */
    val printed: Long = 0,
    val found: Long = 0,
    /** Those with a fingerprint of the newest method. */
    val fingerprints: Long = 0,
) {

    val withoutPicture
        get() = cards - pictures

    val withoutPrice
        get() = cards - prices

    operator fun plus(other: CardCounts): CardCounts =
        CardCounts(
            sets = sets + other.sets,
            cards = cards + other.cards,
            pictures = pictures + other.pictures,
            prices = prices + other.prices,
            lost = lost + other.lost,
            printed = printed + other.printed,
            found = found + other.found,
            fingerprints = fingerprints + other.fingerprints,
        )
}

fun Iterable<CardCounts>.sum(): CardCounts = fold(CardCounts(), CardCounts::plus)
