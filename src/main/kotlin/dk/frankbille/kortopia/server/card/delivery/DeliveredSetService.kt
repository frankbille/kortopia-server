package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.card.CardSet
import dk.frankbille.kortopia.server.card.CardSetRepository
import dk.frankbille.kortopia.server.card.languageOf
import dk.frankbille.kortopia.server.delivery.DeliveryTally
import dk.frankbille.kortopia.server.delivery.LineErrorCode
import dk.frankbille.kortopia.server.delivery.ReadLine
import dk.frankbille.kortopia.server.feed.Change
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** Writes the sets of a delivery that differ from what is there, and counts all of them. */
@Service
@Transactional(propagation = MANDATORY)
class DeliveredSetService(
    private val cardSetRepository: CardSetRepository,
    private val cardRepository: CardRepository,
    private val clock: Clock,
) {

    fun saveSets(
        lines: List<ReadLine<DeliveredSet>>,
        change: Change,
        tally: DeliveryTally,
    ) {
        val ids = lines.map { it.item.id }
        val storedSets = cardSetRepository.findAllById(ids).associateBy { it.id }
        val isAnyRemoved = lines.any { it.item.body == null }
        val setIdsWithCards = if (isAnyRemoved) cardRepository.findSetIdsWithCards(ids.toTypedArray()) else emptySet()
        for (line in lines) {
            val storedSet = storedSets[line.item.id]
            if (line.item.body == null) {
                remove(line, storedSet, hasCards = line.item.id in setIdsWithCards, change, tally)
            } else {
                save(line.item.id, line.item.body, storedSet, change, tally)
            }
        }
    }

    private fun remove(
        line: ReadLine<DeliveredSet>,
        storedSet: CardSet?,
        hasCards: Boolean,
        change: Change,
        tally: DeliveryTally,
    ) {
        when {
            storedSet == null || storedSet.isRemoved -> {
                tally.unchanged++
            }

            hasCards -> {
                tally.refuse(line.refuse(LineErrorCode.SET_HAS_CARDS, "The set still has cards"))
            }

            else -> {
                storedSet.remove(change.revision, clock.millis())
                tally.removed++
            }
        }
    }

    private fun save(
        setId: String,
        body: String,
        storedSet: CardSet?,
        change: Change,
        tally: DeliveryTally,
    ) {
        when {
            storedSet == null -> {
                cardSetRepository.save(CardSet(setId, languageOf(setId), body, change.revision, clock.millis()))
                tally.added++
            }

            storedSet.isRemoved || storedSet.body != body -> {
                storedSet.change(body, change.revision, clock.millis())
                tally.changed++
            }

            else -> {
                tally.unchanged++
            }
        }
    }
}
