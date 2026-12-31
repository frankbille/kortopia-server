package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.card.CardCorrectionRepository
import dk.frankbille.kortopia.server.card.CardCorrectionService
import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.card.CorrectedFields
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode

/**
 * The list of all corrected cards. There are few of them, so all are read and the pages are made here: a correction
 * is made for a single card now and then, not for thousands.
 */
@Service
class CorrectionsPageService(
    private val cardCorrectionRepository: CardCorrectionRepository,
    private val cardRepository: CardRepository,
    private val cardCorrectionService: CardCorrectionService,
    private val objectMapper: ObjectMapper,
) {

    /** All corrected cards, the newest first. A removed card keeps its corrections and is listed too. */
    fun findAll(): List<CorrectedCardRow> {
        val corrections = cardCorrectionRepository.findAllByOrderByUpdatedAtDesc()
        if (corrections.isEmpty()) {
            return emptyList()
        }
        val bodies =
            cardRepository
                .findContentWithRemoved(corrections.map { it.getId() }.toTypedArray())
                .associateBy { it.id }
        return corrections.mapNotNull { correction ->
            val content = bodies[correction.getId()] ?: return@mapNotNull null
            val fields = CorrectedFields(objectMapper.readTree(correction.fields) as ObjectNode)
            val delivered = objectMapper.readTree(content.body) as ObjectNode
            val effective = objectMapper.readTree(cardCorrectionService.effectiveBody(content.body, fields))
            val deliveredVersions =
                (delivered.get("versions") as? ArrayNode)?.values()?.map { it.asString() }.orEmpty()
            val unneeded =
                fields.redundantFields(delivered).map(::titleOf) +
                    fields.addedVersions().filter { it.version in deliveredVersions }.map { "Version ${it.version}" }
            val sourceChanged =
                fields.sourceChangedFields(delivered).map(::titleOf) +
                    fields
                        .addedVersions()
                        .filter { fields.isSourceChanged(it, deliveredVersions) }
                        .map { "Version ${it.version}" }
            CorrectedCardRow(
                id = correction.getId(),
                name = effective.get("name")?.asString().orEmpty(),
                address = PageAddresses.card(correction.getId()),
                fieldsText =
                    fields.correctedFields().joinToString(", ") {
                        CardCorrections.FIELD_TITLES.getOrElse(it) { it }
                    },
                updatedAt = correction.updatedAt,
                unneededText = unneeded.joinToString(", ").ifEmpty { null },
                sourceChangedText = sourceChanged.joinToString(", ").ifEmpty { null },
            )
        }
    }

    private fun titleOf(field: String): String = CardCorrections.FIELD_TITLES.getOrElse(field) { field }
}
