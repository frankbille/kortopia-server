package dk.frankbille.kortopia.server.card.index

import dk.frankbille.kortopia.server.card.CardCorrectionService
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.feed.FeedService
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import kotlin.concurrent.thread

private const val CARDS_CHECKED_AT_ONCE = 2000

/**
 * The index has what is inside a card's JSON and the database has to look for or count. The database can read JSON, but
 * it takes too long for all cards, and it doesn't find `Pébblit` for `pebblit`.
 *
 * It can't stay wrong: it is written in the same transaction as the card, and all of it is compared with the cards each
 * time the server starts. So it is also right after an older version has been running, after a restore, and when
 * [indexCard] is changed. Nothing the app gets comes from here.
 */
@Service
class CardIndexService(
    private val cardIndexRepository: CardIndexRepository,
    private val cardIndexBatchRepository: CardIndexBatchRepository,
    private val cardCorrectionService: CardCorrectionService,
    private val feedService: FeedService,
    private val objectMapper: ObjectMapper,
) {

    /** Before that, some cards may not be found. It takes a moment after the start. */
    @Volatile
    var isReady = false
        protected set

    fun indexCard(
        cardId: String,
        body: String,
    ): IndexedCard {
        val card = objectMapper.readTree(body)
        val otherNames =
            card
                .get("names")
                ?.values()
                .orEmpty()
                .map { plainText(it.asString()) }
        val names = (listOf(card.findPlainText("name")) + otherNames).filter { it.isNotEmpty() }.distinct()
        val number = card.findPlainText("number")
        val numbers =
            "$number ${card.findPlainText("printed")}"
                .split(' ')
                .filter { it.isNotEmpty() }
                .map(::withoutLeadingZeros)
                .distinct()
        val plainId = plainText(cardId)
        return IndexedCard(
            names = names.joinToString("\n", "\n", "\n"),
            keys = numbers.joinToString(" ", " ", " ") + "\n$plainId\n${plainId.substringAfter('/')}",
            number = number.takeIf { it.isNotEmpty() && it.all(::isDigit) }?.toIntOrNull(),
        )
    }

    /** @param bodies by the id of the card */
    @Transactional(propagation = MANDATORY)
    fun saveCards(bodies: Map<String, String>) =
        cardIndexBatchRepository.save(bodies.mapValues { (cardId, body) -> indexCard(cardId, body) })

    @EventListener(ApplicationReadyEvent::class)
    fun startCheck() {
        thread(name = "card-index", isDaemon = true) { check() }
    }

    /** Corrects what differs from the cards, and says how many that were. Reading holds nobody up. */
    fun check(): Int {
        try {
            val correctedCards = correctAll()
            isReady = true
            if (correctedCards > 0) {
                log.info("Made the index of {} cards", correctedCards)
            }
            return correctedCards
        } catch (exception: Exception) {
            log.error("The index of the cards couldn't be checked", exception) // tried again by HousekeepingService
            return 0
        }
    }

    private fun correctAll(): Int {
        var correctedCards = 0
        var afterId = ""
        while (true) {
            val cards = cardIndexRepository.findCardsAfter(afterId, Limit.of(CARDS_CHECKED_AT_ONCE))
            val wrongCards = findCorrections(cards)
            if (wrongCards.isNotEmpty()) {
                correctedCards += correct(wrongCards.keys)
            }
            afterId = cards.lastOrNull()?.cardId ?: return correctedCards
        }
    }

    /** Looks once more, now that nobody else can write cards. */
    private fun correct(cardIds: Set<String>): Int =
        feedService.write(FeedName.CARDS) {
            val corrections = findCorrections(cardIndexRepository.findCards(cardIds.toTypedArray()))
            cardIndexBatchRepository.save(corrections)
            corrections.size
        }

    /** What the index should have of those that are wrong or missing in it, by the id of the card. */
    private fun findCorrections(cards: List<CardWithEntry>): Map<String, IndexedCard> {
        // The index follows what the app gets, so corrections are applied to what was delivered.
        val effective = cardCorrectionService.effectiveBodies(cards.associate { it.cardId to it.body })
        val corrections = LinkedHashMap<String, IndexedCard>()
        for (card in cards) {
            val indexedCard = indexCard(card.cardId, effective.getValue(card.cardId))
            if (card.indexedCard != indexedCard) {
                corrections[card.cardId] = indexedCard
            }
        }
        return corrections
    }

    private fun isDigit(character: Char): Boolean = character in '0'..'9'

    private fun JsonNode.findPlainText(field: String): String = plainText(get(field)?.asString().orEmpty())

    private companion object {

        val log = LoggerFactory.getLogger(CardIndexService::class.java)!!
    }
}
