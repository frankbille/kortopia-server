package dk.frankbille.kortopia.server.carddelivery

import tools.jackson.databind.JsonNode

/** As stored in `card.details`. */
data class CardDetails(
    val references: List<ReferenceLine>?,
    val extra: JsonNode?,
)
