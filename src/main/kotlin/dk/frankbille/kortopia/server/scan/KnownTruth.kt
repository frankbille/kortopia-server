package dk.frankbille.kortopia.server.scan

import jakarta.persistence.Embeddable
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated

/** What is known about a scan, with the card it really was if somebody said so. */
@Embeddable
data class KnownTruth(
    @Enumerated(EnumType.STRING)
    val truth: Truth,
    val rightCardId: String?,
)
