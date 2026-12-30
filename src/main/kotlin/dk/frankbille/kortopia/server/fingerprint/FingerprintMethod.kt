package dk.frankbille.kortopia.server.fingerprint

import dk.frankbille.kortopia.server.exceptions.ErrorCode.NOT_FOUND
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import org.springframework.http.HttpStatus

/**
 * The ways of making fingerprints that this server takes in and gives out, the oldest first. The same list is in the
 * contract. Two fingerprints can only be compared when they were made in the same way. How a method is added, and an
 * old one goes away, is in docs/ARCHITECTURE.md.
 */
enum class FingerprintMethod(
    /** In the database, in addresses, and in the cursors that phones have. */
    val id: String,
    /** Of one fingerprint. */
    val bytes: Int,
) {
    /** Apple's Vision, revision 2, with version 1 of the app's crops: 768 numbers for the artwork, and 768 for all. */
    VISION2_CROP1("vision2-crop1", bytes = 2 * 768 * Short.SIZE_BYTES),
    ;

    companion object {

        val NEWEST: FingerprintMethod = entries.last()

        fun get(id: String): FingerprintMethod =
            entries.firstOrNull { it.id == id } ?: throw UnknownFingerprintMethodException()
    }
}

class UnknownFingerprintMethodException :
    ErrorCodeException("This server has no fingerprints made by that method", NOT_FOUND, HttpStatus.NOT_FOUND)
