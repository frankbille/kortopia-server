package dk.frankbille.kortopia.server.card.index

/** A card, and what the index has of it now. */
class CardWithEntry(
    val cardId: String,
    val body: String,
    names: String?,
    keys: String?,
    number: Int?,
) {

    /** Null when it isn't in the index. */
    val indexedCard: IndexedCard? = if (names == null || keys == null) null else IndexedCard(names, keys, number)
}
