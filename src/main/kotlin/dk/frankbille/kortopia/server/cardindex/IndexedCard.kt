package dk.frankbille.kortopia.server.cardindex

/** What [CardIndexEntry] has of a card. */
data class IndexedCard(
    val names: String,
    val keys: String,
    val number: Int?,
)
