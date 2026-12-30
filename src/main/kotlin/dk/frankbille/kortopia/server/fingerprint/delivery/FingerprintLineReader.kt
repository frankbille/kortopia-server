package dk.frankbille.kortopia.server.fingerprint.delivery

import dk.frankbille.kortopia.server.delivery.StrictJson
import dk.frankbille.kortopia.server.delivery.checkCatalogId
import dk.frankbille.kortopia.server.delivery.requireInLine
import dk.frankbille.kortopia.server.fingerprint.FingerprintMethod
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode
import java.util.Base64

private const val MOST_FINGERPRINTS = 10
private val CHECKSUM = Regex("[0-9a-f]{64}")

/** Checks a line with the fingerprints of a card. What is in a fingerprint is for the scanner to know. */
@Component
class FingerprintLineReader(
    private val objectMapper: ObjectMapper,
) {

    fun read(
        json: ObjectNode,
        method: FingerprintMethod,
    ): DeliveredFingerprint {
        val line = StrictJson.convertLine(json, FingerprintLine::class)
        val cardId = checkCatalogId(line.card)
        if (line.removed == true) {
            requireInLine(line.fingerprints.isNullOrEmpty()) { "A line has either 'fingerprints' or 'removed'" }
            return DeliveredFingerprint(cardId, content = null)
        }
        val fingerprints = line.fingerprints.orEmpty()
        requireInLine(fingerprints.isNotEmpty()) { "'fingerprints' is missing. A card without any has 'removed'" }
        requireInLine(fingerprints.size <= MOST_FINGERPRINTS) {
            "'fingerprints' may have at most $MOST_FINGERPRINTS"
        }
        val content =
            FingerprintContent(
                amount = fingerprints.size,
                pictures = objectMapper.writeValueAsString(fingerprints.map { checkPicture(it?.picture) }),
                bytes =
                    fingerprints
                        .map { decode(it?.data, method) }
                        .reduce(ByteArray::plus),
            )
        return DeliveredFingerprint(cardId, content)
    }

    private fun checkPicture(checksum: String?): String {
        requireInLine(checksum != null && CHECKSUM.matches(checksum)) {
            "'picture' must be the SHA-256 of the picture, as 64 small hexadecimal digits"
        }
        return checksum
    }

    private fun decode(
        data: String?,
        method: FingerprintMethod,
    ): ByteArray {
        val bytes = data?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
        requireInLine(bytes != null) { "'data' must be the fingerprint as base64" }
        requireInLine(bytes.size == method.bytes) {
            "A fingerprint of ${method.id} has ${method.bytes} bytes, and this has ${bytes.size}"
        }
        return bytes
    }
}
