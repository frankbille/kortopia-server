package dk.frankbille.kortopia.server.fingerprint.delivery

/** `PictureFingerprint` in the contract. */
data class PictureFingerprintLine(
    /** The checksum of the picture it was made from. */
    val picture: String? = null,
    /** The fingerprint, as base64. */
    val data: String? = null,
)
