package dk.frankbille.kortopia.server.card.delivery

import dk.frankbille.kortopia.server.card.Card
import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.card.CardSet
import dk.frankbille.kortopia.server.card.CardSetRepository
import dk.frankbille.kortopia.server.card.addFields
import dk.frankbille.kortopia.server.card.fieldsOf
import dk.frankbille.kortopia.server.delivery.DeliveredContent
import dk.frankbille.kortopia.server.delivery.DeliveryKind
import dk.frankbille.kortopia.server.delivery.DeliveryResult
import dk.frankbille.kortopia.server.delivery.DeliveryRules
import dk.frankbille.kortopia.server.delivery.DeliveryService
import dk.frankbille.kortopia.server.price.statistics.PriceDayService
import dk.frankbille.kortopia.server.synckey.Deliverer
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service

private const val ROWS_READ_AT_ONCE = 5000
private const val REMOVED = "\"removed\":true"

@Service
class CardDeliveryService(
    private val deliveryService: DeliveryService,
    private val setLineHandler: SetLineHandler,
    private val cardLineHandler: CardLineHandler,
    private val cardSetRepository: CardSetRepository,
    private val cardRepository: CardRepository,
    private val priceDayService: PriceDayService,
) {

    fun deliverSets(
        deliverer: Deliverer,
        content: DeliveredContent,
        isStrict: Boolean,
        allowedRemovals: Int,
    ): DeliveryResult =
        deliveryService.receive(DeliveryKind.SETS, deliverer) { delivery ->
            deliveryService.saveLines(delivery, content, DeliveryRules(isStrict, allowedRemovals), setLineHandler)
        }

    fun deliverCards(
        deliverer: Deliverer,
        content: DeliveredContent,
        isStrict: Boolean,
        allowedRemovals: Int,
    ): DeliveryResult =
        deliveryService.receive(DeliveryKind.CARDS, deliverer) { delivery ->
            val rules = DeliveryRules(isStrict, allowedRemovals)
            val result = deliveryService.saveLines(delivery, content, rules, cardLineHandler)
            if (result.isSaved) {
                priceDayService.wake()
            }
            result
        }

    /** All sets as they were delivered, read a part at a time while somebody takes them. */
    fun readSets(): Sequence<String> =
        readAll({ cardSetRepository.findByIdGreaterThanOrderById(it, Limit.of(ROWS_READ_AT_ONCE)) }, CardSet::getId)
            .map { addFields(it.body, if (it.isRemoved) REMOVED else "") }

    /** All cards as they were delivered, read a part at a time while somebody takes them. */
    fun readCards(): Sequence<String> =
        readAll({ cardRepository.findByIdGreaterThanOrderById(it, Limit.of(ROWS_READ_AT_ONCE)) }, Card::id)
            .map {
                addFields(
                    it.body,
                    "\"position\":${it.position}",
                    fieldsOf(it.details),
                    if (it.isRemoved) REMOVED else "",
                )
            }

    private fun <T> readAll(
        readAfter: (String) -> List<T>,
        getId: (T) -> String,
    ): Sequence<T> =
        generateSequence(readAfter("")) { rows ->
            if (rows.size < ROWS_READ_AT_ONCE) null else readAfter(getId(rows.last()))
        }.flatten()
}
