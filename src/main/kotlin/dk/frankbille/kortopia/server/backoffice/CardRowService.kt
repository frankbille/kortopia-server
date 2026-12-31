package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.card.CardCorrectionService
import dk.frankbille.kortopia.server.card.CorrectedFields
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

/** The lines of a list of cards, which more than one page shows. It only reads, without a transaction. */
@Service
class CardRowService(
    private val cardRowRepository: CardRowRepository,
    private val cardCorrectionService: CardCorrectionService,
    private val objectMapper: ObjectMapper,
) {

    /** In the order of [cardIds]. Those that aren't there are left out. */
    fun findRows(cardIds: List<String>): List<CardRow> {
        if (cardIds.isEmpty()) {
            return emptyList()
        }
        val prices = findPrices(cardIds)
        val corrections = cardCorrectionService.findFor(cardIds.toTypedArray())
        val rows =
            cardRowRepository
                .findCards(cardIds)
                .map { buildRow(it, prices[it.id].orEmpty(), corrections[it.id]) }
                .associateBy { it.id }
        return cardIds.mapNotNull(rows::get)
    }

    /** By the id of the card. */
    private fun findPrices(cardIds: List<String>): Map<String, List<PriceNow>> =
        cardRowRepository
            .findPrices(cardIds)
            .groupBy({ it.cardId }) {
                PriceNow(
                    version = it.version,
                    source = it.source,
                    currency = it.currency,
                    day = it.day.toLong(),
                    market = it.market?.toLong(),
                    low = it.low?.toLong(),
                    behind = it.behind.toLong(),
                )
            }

    private fun buildRow(
        card: StoredCardRow,
        prices: List<PriceNow>,
        corrections: CorrectedFields?,
    ): CardRow {
        val body = objectMapper.readTree(cardCorrectionService.effectiveBody(card.body, corrections))
        // The versions the card has, and any other that has a price.
        val listedVersions =
            body
                .get("versions")
                ?.values()
                .orEmpty()
                .map { it.asString() }
        val versions = (listedVersions + prices.map { it.version }).distinct()
        val smallPicture = card.smallImage?.let { PageAddresses.picture(card.id, "small", it) }
        return CardRow(
            id = card.id,
            name = body.findText("name").orEmpty(),
            number = body.findText("number").orEmpty(),
            printed = body.findText("printed"),
            versions = versions.map { version -> VersionPrice(version, prices.filter { it.version == version }) },
            picture = smallPicture ?: card.largeImage?.let { PageAddresses.picture(card.id, "large", it) },
            set = card.setId,
            setName =
                objectMapper
                    .readTree(card.setBody)
                    .findText("name")
                    .orEmpty(),
            references = findReferences(objectMapper.readTree(card.details)),
            changed = card.updatedAt,
            isRemoved = card.isRemoved,
        )
    }

    private fun findReferences(details: JsonNode): List<CardReference> =
        details
            .get("references")
            ?.values()
            .orEmpty()
            .map {
                CardReference(
                    source = it.findText("source").orEmpty(),
                    id = it.findText("id").orEmpty(),
                    version = it.findText("version"),
                )
            }
}
