package dk.frankbille.kortopia.server.fingerprint

/** All the fingerprints that a card has now. As JSON each becomes base64. */
class CardFingerprintsResponse(
    val card: String,
    val fingerprints: List<ByteArray>,
) {

    constructor(changed: ChangedFingerprint, method: FingerprintMethod) : this(
        card = changed.cardId,
        fingerprints =
            (0 until changed.content.size step method.bytes).map {
                changed.content.copyOfRange(it, it + method.bytes)
            },
    )
}
