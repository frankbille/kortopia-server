package dk.frankbille.kortopia.server.fingerprint.delivery

import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.card.languageOf
import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineErrorCode
import dk.frankbille.kortopia.server.delivery.ReadLine
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.fingerprint.FingerprintMethod
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional

/** Writes the fingerprints of a delivery that differ from what is there, and counts the cards. */
@Service
@Transactional(propagation = MANDATORY)
class DeliveredFingerprintService(
    private val storedFingerprintRepository: StoredFingerprintRepository,
    private val cardRepository: CardRepository,
) {

    fun saveFingerprints(
        method: FingerprintMethod,
        lines: List<ReadLine<DeliveredFingerprint>>,
        change: Change,
        tally: DeliveryTally,
    ) {
        val cardIds = lines.map { it.item.cardId }.toTypedArray()
        val presentCardIds = cardRepository.findPresentIds(cardIds)
        val storedContents =
            storedFingerprintRepository
                .findFingerprints(method.id, cardIds)
                .associate { it.cardId to it.content }
        for (line in lines) {
            val cardId = line.item.cardId
            val content = line.item.content
            val storedContent = storedContents[cardId] ?: FingerprintContent.NONE
            when {
                // Also of a card that is removed.
                content == null && storedContent.amount > 0 -> {
                    tally.removed++
                    save(method, cardId, FingerprintContent.NONE, change)
                }

                content == null -> {
                    tally.unchanged++
                }

                cardId !in presentCardIds -> {
                    tally.refuse(line.refuse(LineErrorCode.UNKNOWN_CARD, "There is no such card"))
                }

                content.isSameAs(storedContent) -> {
                    tally.unchanged++
                }

                else -> {
                    if (storedContent.amount == 0) tally.added++ else tally.changed++
                    save(method, cardId, content, change)
                }
            }
        }
    }

    private fun save(
        method: FingerprintMethod,
        cardId: String,
        content: FingerprintContent,
        change: Change,
    ) = storedFingerprintRepository.save(
        method = method.id,
        cardId = cardId,
        language = languageOf(cardId),
        amount = content.amount,
        pictures = content.pictures,
        content = content.bytes,
        revision = change.revision,
    )
}
