package dk.frankbille.kortopia.server.card

import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode

/**
 * The corrections of one card, as kept in `card_correction.fields`: a JSON object with one entry per corrected field,
 * such as `{"name": {"value": "Pebblit II", "who": "mira", "at": 123}}`, where a null value means that the field is
 * made empty, and `"versions": [{"version": "holo", "who": "mira", "at": 123}]` for the versions added to what was
 * delivered. A field that is not in the object follows the deliveries.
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

    fun addedVersions(): List<AddedVersion> =
        (node.get("versions") as? ArrayNode)
            ?.values()
            ?.map { entry ->
                val version = entry as ObjectNode
                AddedVersion(
                    version = version.get("version")?.asString().orEmpty(),
                    who = version.get("who")?.asString().orEmpty(),
                    at = version.get("at")?.asLong() ?: 0,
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

    /** Whether the source says the same as all of the corrections now. */
    fun isRedundantAgainst(deliveredBody: ObjectNode): Boolean {
        val deliveredVersions = (deliveredBody.get("versions") as? ArrayNode)?.values()?.map { it.asString() }.orEmpty()
        return CORRECTABLE_FIELDS.all { isRedundant(it, deliveredBody) } &&
            addedVersions().all { it.version in deliveredVersions }
    }

    private fun entry(field: String): ObjectNode? = node.get(field) as? ObjectNode
}
