package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.card.LONGEST_NAME
import dk.frankbille.kortopia.server.card.LONGEST_NUMBER
import dk.frankbille.kortopia.server.card.LONGEST_PRINTED
import dk.frankbille.kortopia.server.card.LONGEST_RARITY
import dk.frankbille.kortopia.server.card.MOST_VERSIONS
import dk.frankbille.kortopia.server.delivery.StrictJson
import dk.frankbille.kortopia.server.delivery.checkCatalogId
import dk.frankbille.kortopia.server.delivery.checkOptionalText
import dk.frankbille.kortopia.server.delivery.checkText
import dk.frankbille.kortopia.server.delivery.checkVersion
import dk.frankbille.kortopia.server.delivery.isWholeText
import dk.frankbille.kortopia.server.delivery.requireInLine
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode

private const val LONGEST_SOURCE = 40
private const val LONGEST_REFERENCE = 100
private const val HIGHEST_POSITION = 1_000_000
private const val MOST_REFERENCES = 200
private const val MOST_BYTES_OF_EXTRA = 16 * 1024

/** Checks a line with a card, and makes the text that is stored of it. */
@Component
class CardLineReader(
    private val objectMapper: ObjectMapper,
) {

    fun read(line: ObjectNode): DeliveredCard {
        val card = StrictJson.convertLine(line, CardLine::class)
        val id = checkCatalogId(card.id)
        val setId = card.set?.let(::checkCatalogId)
        val name = checkText("name", card.name, LONGEST_NAME, shortest = 1)
        val names = checkOtherNames(card.names)
        val number = checkText("number", card.number, LONGEST_NUMBER)
        val printed = checkOptionalText("printed", card.printed, LONGEST_PRINTED)
        requireInLine(card.position == null || card.position in 0..HIGHEST_POSITION) {
            "'position' must be from 0 to 1000000"
        }
        val versions = checkVersions(card.versions.orEmpty())
        val illustrator = checkOptionalText("illustrator", card.illustrator, LONGEST_NAME)
        val rarity = checkOptionalText("rarity", card.rarity, LONGEST_RARITY)
        val category = checkOptionalText("category", card.category, LONGEST_RARITY)
        val details = CardDetails(checkReferences(card.references), checkExtra(card.extra))
        if (card.removed == true) {
            return DeliveredCard(id, content = null)
        }
        requireInLine(setId != null) { "'set' is missing" }
        requireInLine(name != null) { "'name' is missing" }
        requireInLine(number != null) { "'number' is missing" }
        val body =
            CardBody(
                id = id,
                set = setId,
                name = name,
                names = names,
                number = number,
                printed = printed,
                versions = versions,
                illustrator = illustrator,
                rarity = rarity,
                category = category,
                reprinted = card.reprinted == true,
                stamped = card.stamped == true,
            )
        val content =
            DeliveredCardContent(
                setId = setId,
                position = card.position?.toInt() ?: 0,
                body = objectMapper.writeValueAsString(body),
                details = objectMapper.writeValueAsString(details),
            )
        return DeliveredCard(id, content)
    }

    private fun checkVersions(versions: List<String?>): List<String> {
        requireInLine(versions.size <= MOST_VERSIONS) { "'versions' may have at most 100" }
        return versions.map { version ->
            requireInLine(version != null) { "A version must be text" }
            checkVersion(version)
        }
    }

    private fun checkReferences(references: List<ReferenceLine?>?): List<ReferenceLine>? {
        if (references.isNullOrEmpty()) {
            return null
        }
        requireInLine(references.size <= MOST_REFERENCES) { "'references' may have at most 200" }
        return references.map { reference ->
            requireInLine(reference?.source != null && reference.id != null) { "A reference needs 'source' and 'id'" }
            checkText("references.source", reference.source, LONGEST_SOURCE)
            checkText("references.id", reference.id, LONGEST_REFERENCE)
            reference.version?.let(::checkVersion)
            reference
        }
    }

    private fun checkExtra(extra: JsonNode?): JsonNode? {
        if (extra == null || extra.isNull) {
            return null
        }
        requireInLine(extra is ObjectNode) { "'extra' must be an object" }
        if (extra.isEmpty) {
            return null
        }
        val sortedExtra = sortFields(extra)
        val text = objectMapper.writeValueAsString(sortedExtra)
        requireInLine(text.toByteArray().size <= MOST_BYTES_OF_EXTRA && isWholeText(text)) {
            "'extra' may be at most 16 KB"
        }
        return sortedExtra
    }

    /** The fields of all objects in order, so that the order they were sent in doesn't count as a change. */
    private fun sortFields(node: JsonNode): JsonNode =
        when (node) {
            is ObjectNode -> {
                val sortedNode = objectMapper.createObjectNode()
                node
                    .properties()
                    .sortedBy { it.key }
                    .forEach { sortedNode.set(it.key, sortFields(it.value)) }
                sortedNode
            }

            is ArrayNode -> {
                val sortedNode = objectMapper.createArrayNode()
                node.forEach { sortedNode.add(sortFields(it)) }
                sortedNode
            }

            else -> {
                node
            }
        }
}
