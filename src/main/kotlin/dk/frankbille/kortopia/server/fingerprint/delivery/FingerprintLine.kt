package dk.frankbille.kortopia.server.fingerprint.delivery

/** `FingerprintLine` in the contract. */
data class FingerprintLine(
    val card: String? = null,
    val fingerprints: List<PictureFingerprintLine?>? = null,
    val removed: Boolean? = null,
)
