package dk.frankbille.kortopia.server.backoffice

/** What [CardRowRepository] reads of a card and its set. */
data class StoredCardRow(
    val id: String,
    val setId: String,
    val body: String,
    val details: String,
    val smallImage: String?,
    val largeImage: String?,
    val updatedAt: Long,
    val isRemoved: Boolean,
    val setBody: String,
)
