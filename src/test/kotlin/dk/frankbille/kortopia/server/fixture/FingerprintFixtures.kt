package dk.frankbille.kortopia.server.fixture

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Contract
import dk.frankbille.kortopia.server.web.sha256
import org.assertj.core.api.Assertions.assertThat
import java.util.Base64
import kotlin.random.Random

// Everything here is made up: a fingerprint is random bytes of the right size.

const val METHOD = "vision2-crop1"

private const val BYTES_OF_A_FINGERPRINT = 3072

fun fingerprint(seed: Int): ByteArray = Random(seed).nextBytes(BYTES_OF_A_FINGERPRINT)

fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

/** As a phone gets it. */
fun encodedFingerprint(seed: Int): String = base64(fingerprint(seed))

/** The checksum of the picture that [fingerprint] of the same number was made from. */
fun pictureChecksum(seed: Int): String = sha256("picture $seed".toByteArray())

fun pictureFingerprint(
    picture: String?,
    data: String?,
): Map<String, Any?> =
    buildMap {
        if (picture != null) put("picture", picture)
        if (data != null) put("data", data)
    }

fun fingerprintLine(
    card: String,
    vararg seeds: Int,
): Map<String, Any?> =
    mapOf(
        "card" to card,
        "fingerprints" to seeds.map { pictureFingerprint(pictureChecksum(it), encodedFingerprint(it)) },
    )

fun removedFingerprints(card: String): Map<String, Any?> = mapOf("card" to card, "removed" to true)

fun Client.fingerprints(
    vararg lines: Any,
    query: String = "",
) = deliver("/ingest/fingerprints?method=$METHOD$query", lines.toList()).saved()

/** The list of what the server has: each card with the checksums of its pictures. */
fun Client.listedFingerprints(): List<Pair<String, List<String>>> =
    get("/ingest/fingerprints?method=$METHOD")
        .also { assertThat(it.status).describedAs(it.text).isEqualTo(200) }
        .also { answer ->
            answer.text
                .lines()
                .filter { it.isNotEmpty() }
                .forEach { Contract.checkLine("FingerprintPictures", it) }
        }.lines
        .map { line -> line.get("card").asString() to line.get("pictures").values().map { it.asString() } }
