package dk.frankbille.kortopia.server.card.delivery

import tools.jackson.databind.JsonNode

/** `CardLine` in the contract. */
data class CardLine(
    val id: String? = null,
    val set: String? = null,
    val name: String? = null,
    val names: Map<String, String?>? = null,
    val number: String? = null,
    val printed: String? = null,
    val position: Long? = null,
    val versions: List<String?>? = null,
    val illustrator: String? = null,
    val rarity: String? = null,
    val category: String? = null,
    val reprinted: Boolean? = null,
    val stamped: Boolean? = null,
    val references: List<ReferenceLine?>? = null,
    val extra: JsonNode? = null,
    val removed: Boolean? = null,
)
