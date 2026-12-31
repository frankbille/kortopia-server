package dk.frankbille.kortopia.server.scan

import jakarta.persistence.Column
import jakarta.persistence.Convert
import jakarta.persistence.Embeddable
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated

/** What a version of the scanner answered, and what it had to go by. It is never changed. */
@Embeddable
data class ScannerAnswer(
    /** The version of iOS. */
    val system: String,
    @Enumerated(EnumType.STRING)
    @Column(name = "answer")
    val kind: AnswerKind,
    /** The card it answered with. */
    val cardId: String?,
    /** As the scanner names it. The server needn't know it. */
    val rule: String?,
    /** How many frames of the camera it took. */
    val frames: Int?,
    /** The cards it asked about. */
    @Convert(converter = LinesConverter::class)
    @Column(name = "offered")
    val offeredCardIds: List<String>,
    /** The most alike first. */
    @Convert(converter = ConsideredCardsConverter::class)
    val considered: List<ConsideredCard>,
    /** The card numbers that were read in the saved picture. */
    @Convert(converter = LinesConverter::class)
    val numbers: List<String>,
    /** How alike the card it answered with was, or else the most alike one. */
    val similarity: Int?,
    /** How far that is ahead of the next one. Less than 0 if another card was more alike. */
    val margin: Int?,
) {

    /** All that it is about. */
    val cardIds: List<String>
        get() = listOfNotNull(cardId) + offeredCardIds + considered.map { it.cardId }
}
