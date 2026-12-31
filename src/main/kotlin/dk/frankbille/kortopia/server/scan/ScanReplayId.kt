package dk.frankbille.kortopia.server.scan

import jakarta.persistence.Embeddable
import java.io.Serializable

/** There is one replay of a scan for each version of the app and of the scanner's data. */
@Embeddable
data class ScanReplayId(
    val userId: String,
    val scanId: String,
    val app: String,
    val data: String,
) : Serializable
