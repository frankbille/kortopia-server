package dk.frankbille.kortopia.server.fingerprint.delivery

/** A line of a delivery, checked. */
class DeliveredFingerprint(
    val cardId: String,
    /** The fingerprints of the card, or null when it is to have none. */
    val content: FingerprintContent?,
)
