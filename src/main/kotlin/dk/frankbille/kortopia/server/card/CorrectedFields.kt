package dk.frankbille.kortopia.server.card

import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode

/**
 * The corrections of one card, as kept in `card_correction.fields`: a JSON object with one entry per corrected field,
 * such as `{"name": {"value": "Pebblit II", "who": "mira", "at": 123, "source": "Pebblit"}}`, where a null value means
 * that the field is made empty, `source` is what the page showed the source said when the correction was made or last
 * kept, and `"versions"` holds the added ones, each with the versions the source had then. A field that is not in the
 * object follows the deliveries.
 *
 * It is read here and built by `card.correction.CardCorrectionWriteService`, which owns the object.
 */
class CorrectedFields(
    private val node: ObjectNode,
) {

    fun isEmpty(): Boolean = node.isEmpty

    fun has(field: String): Boolean = node.has(field)

    /** The corrected value, or null when the field is made empty. Only asked for when [has] is true. */
    fun value(field: String): String? = entry(field)?.get("value")?.takeIf { !it.isNull }?.asString()

    fun who(field: String): String? = entry(field)?.get("who")?.asString()

    fun at(field: String): Long? = entry(field)?.get("at")?.asLong()

    /**
     * What the source said for the field when the correction was made or last kept, as the page showed it, or null
     * when it said nothing. Null also when no baseline was kept, which [isSourceChanged] treats as nothing to compare
     * with.
     */
    fun source(field: String): String? = entry(field)?.get("source")?.takeIf { !it.isNull }?.asString()

    fun addedVersions(): List<AddedVersion> =
        (node.get("versions") as? ArrayNode)
            ?.values()
            ?.map { entry ->
                val version = entry as ObjectNode
                AddedVersion(
                    version = version.get("version")?.asString().orEmpty(),
                    who = version.get("who")?.asString().orEmpty(),
                    at = version.get("at")?.asLong() ?: 0,
                    source =
                        (version.get("source") as? ArrayNode)
                            ?.values()
                            ?.map { it.asString() }
                            ?.toList(),
                )
            }.orEmpty()

    /** The names of the corrected fields, and "versions" when versions are added. */
    fun correctedFields(): List<String> =
        CORRECTABLE_FIELDS.filter(::has) + listOfNotNull("versions".takeIf { addedVersions().isNotEmpty() })

    /** Puts the corrections on a delivered body, which then is what the app and the pages get. */
    fun applyTo(body: ObjectNode) {
        for (field in CORRECTABLE_FIELDS) {
            val entry = entry(field) ?: continue
            val value = entry.get("value")
            if (value == null || value.isNull) {
                body.remove(field)
            } else {
                body.put(field, value.asString())
            }
        }
        val added = node.get("versions") as? ArrayNode
        if (added != null && !added.isEmpty) {
            val versions = body.get("versions") as? ArrayNode ?: body.putArray("versions")
            for (entry in added) {
                val version = (entry as ObjectNode).get("version")?.asString().orEmpty()
                if (versions.none { it.asString() == version }) {
                    versions.add(version)
                }
            }
        }
    }

    /** Whether the source says the same as this correction now, so that it is no longer needed. */
    fun isRedundant(
        field: String,
        deliveredBody: ObjectNode,
    ): Boolean {
        val entry = entry(field) ?: return true
        val value = entry.get("value")
        val delivered = deliveredBody.get(field)
        return if (value == null || value.isNull) {
            delivered == null || delivered.isNull
        } else {
            delivered != null && !delivered.isNull && delivered.asString() == value.asString()
        }
    }

    /**
     * Whether the source says something else now than the page showed when the correction was last saved, and not the
     * same as the correction: the administrator should see that it is new, with both values.
     */
    fun isSourceChanged(
        field: String,
        deliveredBody: ObjectNode,
    ): Boolean {
        val entry = entry(field) ?: return false
        if (!entry.has("source")) {
            return false
        }
        val now = deliveredBody.get(field)?.takeIf { !it.isNull }?.asString()
        return now != entry.get("source")?.takeIf { !it.isNull }?.asString() && now != value(field)
    }

    /** The same for an added version, against the versions the source has now, without regard to their order. */
    fun isSourceChanged(
        version: AddedVersion,
        deliveredVersions: List<String>,
    ): Boolean =
        version.source != null &&
            deliveredVersions.sorted() != version.source.sorted() &&
            version.version !in deliveredVersions

    /** The corrected fields that the source has caught up with. */
    fun redundantFields(deliveredBody: ObjectNode): List<String> =
        CORRECTABLE_FIELDS.filter { has(it) && isRedundant(it, deliveredBody) }

    /** The corrected fields where the source says something new since they were corrected. */
    fun sourceChangedFields(deliveredBody: ObjectNode): List<String> =
        CORRECTABLE_FIELDS.filter { has(it) && isSourceChanged(it, deliveredBody) }

    private fun entry(field: String): ObjectNode? = node.get(field) as? ObjectNode
}
