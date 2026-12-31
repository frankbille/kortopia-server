package dk.frankbille.kortopia.server.scan

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated

/** What follows from an answer and what is known about the scan. Saved, so that very many can be counted quickly. */
@Embeddable
data class Judgement(
    @Enumerated(EnumType.STRING)
    val outcome: ScanOutcome,
    /** Of the right card among those that were considered, from 1. */
    val rightPlace: Int?,
    /** The card that the right one was mixed up with: the wrong answer, or the most alike of the others it asked about. */
    val mixedCardId: String?,
    /** That card looks the same as the right one. */
    @Column(name = "same_picture")
    val isSamePicture: Boolean,
    @Enumerated(EnumType.STRING)
    val numberReading: NumberReading,
)
