package dk.frankbille.kortopia.server.fixture

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.fingerprint.FingerprintMethod
import java.util.Base64

// Everything here is made up.

/** A line with one fingerprint of the newest method. The server doesn't look at what is in it. */
fun fingerprint(card: String): Map<String, Any?> {
    val data =
        Base64.getEncoder().encodeToString(
            ByteArray(FingerprintMethod.NEWEST.bytes) { card.hashCode().toByte() },
        )
    return mapOf("card" to card, "fingerprints" to listOf(mapOf("picture" to "0".repeat(64), "data" to data)))
}

fun Client.fingerprints(vararg lines: Any) =
    deliver("/ingest/fingerprints?method=${FingerprintMethod.NEWEST.id}", lines.toList()).saved()

fun noFingerprint(card: String): Map<String, Any?> = mapOf("card" to card, "removed" to true)
