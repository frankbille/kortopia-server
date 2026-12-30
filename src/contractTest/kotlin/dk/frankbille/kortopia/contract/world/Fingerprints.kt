package dk.frankbille.kortopia.contract.world

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import java.util.Base64
import java.util.Random

/**
 * Invented fingerprints: bytes that look like nothing, of the size of the method. Each has a number, which gives the
 * same bytes and the same picture every time.
 */
object Fingerprints {

    private const val METHOD = "vision2-crop1"
    private const val BYTES = 3072

    /** Where the program that delivers sends them, and reads what the server has. */
    const val DELIVERY = "/ingest/fingerprints?method=$METHOD"

    /** Where a phone gets them. */
    const val CHANGES = "/changes/fingerprints?method=$METHOD"

    const val PEBBLIT = 1
    const val FERNLING = 2
    const val FERNLING_REVERSE = 3
    const val JAPANESE_PEBBLIT = 4

    private val names = mapOf(
        PEBBLIT to "Pebblit",
        FERNLING to "Fernling",
        FERNLING_REVERSE to "Fernling in reverse",
        JAPANESE_PEBBLIT to "the Japanese Pebblit",
    )

    fun data(number: Int): String {
        val bytes = ByteArray(BYTES).also { Random(number.toLong()).nextBytes(it) }
        return Base64.getEncoder().encodeToString(bytes)
    }

    /** The checksum of the picture that it was made from. */
    fun picture(number: Int): String =
        Drawings.sha256("picture $number".toByteArray())

    fun line(
        card: String,
        vararg numbers: Int,
    ): Map<String, Any> =
        mapOf(
            "card" to card,
            "fingerprints" to numbers.map { mapOf("picture" to picture(it), "data" to data(it)) },
        )

    fun removed(card: String): Map<String, Any> =
        mapOf("card" to card, "removed" to true)

    /** One for Pebblit in both languages, and two for Fernling. The cards have to be there. */
    fun deliver(deliverer: Client) {
        val lines = listOf(
            line("en/moss1-001", PEBBLIT),
            line("en/moss1-002", FERNLING, FERNLING_REVERSE),
            line("ja/koke1-001", JAPANESE_PEBBLIT),
        )
        deliverer.deliver(DELIVERY, lines).expect(200)
    }

    /** From now on, the kept answers say whose a fingerprint and its picture are. */
    fun call(kept: KeptAnswers) {
        for ((number, name) in names) {
            kept.call(data(number), "fingerprint of $name")
            kept.call(picture(number), "picture of $name")
        }
    }

    /** The names of the pictures, each with its checksum. */
    fun pictures(): Map<String, String> =
        names.entries.associate { (number, name) -> picture(number) to "the picture of $name" }
}
