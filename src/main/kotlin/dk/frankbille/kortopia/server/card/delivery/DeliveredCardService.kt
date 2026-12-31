package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.card.CardCorrectionService
import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.card.CardSetRepository
import dk.frankbille.kortopia.server.card.index.CardIndexService
import dk.frankbille.kortopia.server.card.languageOf
import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineErrorCode
import dk.frankbille.kortopia.server.delivery.ReadLine
import dk.frankbille.kortopia.server.feed.Change
import dk.frankbille.kortopia.server.price.statistics.PriceDayMarkService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** Writes the cards of a delivery that differ from what is there, and counts all of them. */
@Service
@Transactional(propagation = MANDATORY)
class DeliveredCardService(
    private val storedCardRepository: StoredCardRepository,
    private val cardBatchRepository: CardBatchRepository,
    private val cardRepository: CardRepository,
    private val cardSetRepository: CardSetRepository,
    private val cardIndexService: CardIndexService,
    private val cardCorrectionService: CardCorrectionService,
    private val priceDayMarkService: PriceDayMarkService,
    private val clock: Clock,
) {

    fun saveCards(
        lines: List<ReadLine<DeliveredCard>>,
        change: Change,
        tally: DeliveryTally,
    ) {
        val storedCards = storedCardRepository.findCards(lines.map { it.item.id }.toTypedArray()).associateBy { it.id }
        val setIds = lines.mapNotNull { it.item.content?.setId }.distinct()
        val presentSetIds = cardSetRepository.findPresentIds(setIds.toTypedArray())

        val cardsToSave = LinkedHashMap<String, DeliveredCardContent>()
        val cardIdsToRemove = mutableListOf<String>()
        for (line in lines) {
            val cardId = line.item.id
            val content = line.item.content
            val storedCard = storedCards[cardId]
            when {
                content == null && (storedCard == null || storedCard.isRemoved) -> {
                    tally.unchanged++
                }

                content == null -> {
                    tally.removed++
                    cardIdsToRemove.add(cardId)
                }

                content.setId !in presentSetIds || languageOf(content.setId) != languageOf(cardId) -> {
                    val detail = "There is no such set in the card's language"
                    tally.refuse(line.refuse(LineErrorCode.UNKNOWN_SET, detail))
                }

                storedCard == null -> {
                    tally.added++
                    cardsToSave[cardId] = content
                }

                storedCard.isRemoved || storedCard.content != content -> {
                    tally.changed++
                    cardsToSave[cardId] = content
                }

                else -> {
                    tally.unchanged++
                }
            }
        }
        val revivedCardIds = cardsToSave.keys.filter { storedCards[it]?.isRemoved == true }
        save(cardsToSave, change)
        remove(cardIdsToRemove, change)
        priceDayMarkService.markDaysOfCards(cardIdsToRemove + revivedCardIds)
    }

    private fun save(
        cards: Map<String, DeliveredCardContent>,
        change: Change,
    ) {
        if (cards.isNotEmpty()) {
            cardBatchRepository.saveCards(cards, change.revision, clock.millis())
            // The index follows what the app gets, so corrections are applied to what was delivered.
            val bodies = cards.mapValues { (_, content) -> content.body }
            cardIndexService.saveCards(cardCorrectionService.effectiveBodies(bodies))
        }
    }

    private fun remove(
        cardIds: List<String>,
        change: Change,
    ) {
        if (cardIds.isNotEmpty()) {
            cardRepository.remove(cardIds.toTypedArray(), change.revision, clock.millis())
        }
    }
}
