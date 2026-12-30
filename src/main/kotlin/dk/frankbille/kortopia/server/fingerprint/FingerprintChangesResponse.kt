package dk.frankbille.kortopia.server.fingerprint

class FingerprintChangesResponse(
    val cursor: String,
    val more: Boolean,
    val cards: List<CardFingerprintsResponse>,
) {

    constructor(changes: FingerprintChanges) : this(
        cursor = changes.cursor,
        more = changes.hasMore,
        cards = changes.cards.map { CardFingerprintsResponse(it, changes.method) },
    )
}
