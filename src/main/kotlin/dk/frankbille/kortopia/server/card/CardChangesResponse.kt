package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.web.StoredJson

data class CardChangesResponse(
    val cursor: String,
    val more: Boolean,
    val sets: List<StoredJson>,
    val cards: List<StoredJson>,
    val removedSets: List<String>,
    val removedCards: List<String>,
) {

    constructor(changes: CatalogChanges) : this(
        cursor = changes.cursor,
        more = changes.hasMore,
        sets = changes.changes.mapNotNull { if (it.isCard) null else it.json },
        cards = changes.changes.mapNotNull { if (it.isCard) it.json else null },
        removedSets = changes.changes.mapNotNull { if (it.isCard || it.json != null) null else it.id },
        removedCards = changes.changes.mapNotNull { if (!it.isCard || it.json != null) null else it.id },
    )
}
