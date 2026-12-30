package dk.frankbille.kortopia.server.fingerprint.delivery

import dk.frankbille.kortopia.server.delivery.DeliveredContent
import dk.frankbille.kortopia.server.delivery.DeliveryKind
import dk.frankbille.kortopia.server.delivery.DeliveryResult
import dk.frankbille.kortopia.server.delivery.DeliveryRules
import dk.frankbille.kortopia.server.delivery.DeliveryService
import dk.frankbille.kortopia.server.fingerprint.FingerprintMethod
import dk.frankbille.kortopia.server.synckey.Deliverer
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service

private const val ROWS_READ_AT_ONCE = 5000

@Service
class FingerprintDeliveryService(
    private val deliveryService: DeliveryService,
    private val fingerprintLineReader: FingerprintLineReader,
    private val deliveredFingerprintService: DeliveredFingerprintService,
    private val storedFingerprintRepository: StoredFingerprintRepository,
) {

    fun deliverFingerprints(
        deliverer: Deliverer,
        content: DeliveredContent,
        methodId: String,
        isStrict: Boolean,
        allowedRemovals: Int,
    ): DeliveryResult =
        deliveryService.receive(DeliveryKind.FINGERPRINTS, deliverer) { delivery ->
            val method = FingerprintMethod.get(methodId)
            val handler = FingerprintLineHandler(method, fingerprintLineReader, deliveredFingerprintService)
            deliveryService.saveLines(delivery, content, DeliveryRules(isStrict, allowedRemovals), handler)
        }

    /** All cards that have a fingerprint of the method, read a part at a time while somebody takes them. */
    fun readFingerprints(methodId: String): Sequence<DeliveredPicturesResponse> {
        val method = FingerprintMethod.get(methodId)
        return generateSequence(findAfter(method, "")) { rows ->
            if (rows.size < ROWS_READ_AT_ONCE) null else findAfter(method, rows.last().card)
        }.flatten()
    }

    private fun findAfter(
        method: FingerprintMethod,
        cardId: String,
    ): List<DeliveredPicturesResponse> =
        storedFingerprintRepository.findPictures(method.id, cardId, Limit.of(ROWS_READ_AT_ONCE))
}
