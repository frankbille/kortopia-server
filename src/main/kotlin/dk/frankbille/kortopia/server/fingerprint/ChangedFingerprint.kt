package dk.frankbille.kortopia.server.fingerprint

/** What a card has now, and when that changed. */
class ChangedFingerprint(
    val revision: Long,
    val cardId: String,
    /** All of its fingerprints, one after the other. Empty when it no longer has any. */
    val content: ByteArray,
)
