package dk.frankbille.kortopia.server.fingerprint.delivery

/** What a card has before a delivery. */
class StoredFingerprint(
    val cardId: String,
    amount: Int,
    pictures: String,
    bytes: ByteArray,
) {

    val content = FingerprintContent(amount, pictures, bytes)
}
