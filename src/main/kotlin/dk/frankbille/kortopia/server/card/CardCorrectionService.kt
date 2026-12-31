package dk.frankbille.kortopia.server.card

import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode

/**
 * Reads the corrections of cards and applies them. `card.body` stays what was delivered, so that a delivery compares
 * and lists what the source said; what the app, the search and the pages get is the delivered body with the
 * corrections applied, field by field.
 */
@Service
class CardCorrectionService(
    private val cardCorrectionRepository: CardCorrectionRepository,
    private val objectMapper: ObjectMapper,
) {

    /** The corrections of those cards, by the id of the card. One question for all of them, so that a delivery stays quick. */
    fun findFor(cardIds: Array<String>): Map<String, CorrectedFields> {
        if (cardIds.isEmpty()) {
            return emptyMap()
        }
        return cardCorrectionRepository.findFor(cardIds).associate { correction ->
            correction.getId() to CorrectedFields(objectMapper.readTree(correction.fields) as ObjectNode)
        }
    }

    /** What the app and the pages get: the delivered body with the corrections applied. */
    fun effectiveBody(
        cardId: String,
        deliveredBody: String,
        corrections: Map<String, CorrectedFields>,
    ): String = effectiveBody(deliveredBody, corrections[cardId])

    /** What the app and the pages get: the delivered body with the corrections applied. */
    fun effectiveBody(
        deliveredBody: String,
        fields: CorrectedFields?,
    ): String {
        if (fields == null || fields.isEmpty()) {
            return deliveredBody
        }
        val body = objectMapper.readTree(deliveredBody) as ObjectNode
        fields.applyTo(body)
        return objectMapper.writeValueAsString(body)
    }

    /** [deliveredBodies] by the id of the card, with the corrections applied where there are any. */
    fun effectiveBodies(deliveredBodies: Map<String, String>): Map<String, String> {
        if (deliveredBodies.isEmpty()) {
            return deliveredBodies
        }
        val corrections = findFor(deliveredBodies.keys.toTypedArray())
        return deliveredBodies.mapValues { (cardId, body) -> effectiveBody(body, corrections[cardId]) }
    }
}
