package dk.frankbille.kortopia.server.scan

import tools.jackson.databind.JsonNode

/** Each scan is read by itself as a [SentScanInput], so that one that can't be read doesn't stop the others. */
data class SentScansInput(
    val collection: Long,
    val scans: List<JsonNode?>,
)
