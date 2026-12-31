package dk.frankbille.kortopia.server.scan

import tools.jackson.databind.JsonNode

/** Each replay is read by itself as a [SentScanReplayInput]. */
data class SentScanReplaysInput(
    val collection: Long,
    val replays: List<JsonNode?>,
)
