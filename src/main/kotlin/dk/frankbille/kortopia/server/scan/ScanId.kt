package dk.frankbille.kortopia.server.scan

import jakarta.persistence.Embeddable
import java.io.Serializable

@Embeddable
data class ScanId(
    val userId: String,
    /** Made by the phone. */
    val id: String,
) : Serializable
