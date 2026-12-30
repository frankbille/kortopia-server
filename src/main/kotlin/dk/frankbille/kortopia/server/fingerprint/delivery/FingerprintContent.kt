package dk.frankbille.kortopia.server.fingerprint.delivery

/** All the fingerprints of a card, as they are stored. */
class FingerprintContent(
    val amount: Int,
    /** The checksum of the picture that each was made from, as JSON. */
    val pictures: String,
    /** One after the other. */
    val bytes: ByteArray,
) {

    fun isSameAs(other: FingerprintContent): Boolean = pictures == other.pictures && bytes.contentEquals(other.bytes)

    companion object {

        /** The card no longer has any. */
        val NONE = FingerprintContent(amount = 0, pictures = "[]", bytes = ByteArray(0))
    }
}
