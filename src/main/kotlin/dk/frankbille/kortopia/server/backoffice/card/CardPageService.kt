package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.CardRow
import dk.frankbille.kortopia.server.backoffice.CardRowService
import dk.frankbille.kortopia.server.backoffice.CatalogStatisticsService
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.Origin
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.PriceChanges
import dk.frankbille.kortopia.server.backoffice.PriceTotals
import dk.frankbille.kortopia.server.backoffice.Reach
import dk.frankbille.kortopia.server.backoffice.SetCounts
import dk.frankbille.kortopia.server.backoffice.findOtherNames
import dk.frankbille.kortopia.server.backoffice.findText
import dk.frankbille.kortopia.server.card.Card
import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.cardindex.CardIndexService
import dk.frankbille.kortopia.server.image.CardImage
import dk.frankbille.kortopia.server.image.CardImageRepository
import org.springframework.data.domain.Pageable
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

/** What the pages about cards show. It only reads, without a transaction. */
@Service
class CardPageService(
    private val cardPageRepository: CardPageRepository,
    private val cardSearchRepository: CardSearchRepository,
    private val cardRepository: CardRepository,
    private val cardImageRepository: CardImageRepository,
    private val catalogStatisticsService: CatalogStatisticsService,
    private val cardRowService: CardRowService,
    private val cardIndexService: CardIndexService,
    private val priceChanges: PriceChanges,
    private val priceTotals: PriceTotals,
    private val objectMapper: ObjectMapper,
) {

    /** A moment after the start, when the printed sizes and the search may not have all cards yet. */
    val isPreparing
        get() = !cardIndexService.isReady

    fun countCardsFound(
        searchWords: SearchWords,
        language: String?,
    ): Long = cardSearchRepository.countFound(searchWords, language)

    fun findCards(
        searchWords: SearchWords,
        language: String?,
        offset: Long,
        limit: Int,
    ): List<CardRow> =
        cardRowService.findRows(
            cardSearchRepository.findCardIds(searchWords, language, Math.toIntExact(offset), limit),
        )

    fun findCardsOfSet(
        setId: String,
        shownCards: ShownCards,
        pageable: Pageable,
    ): List<CardRow> {
        val cardIds =
            when (shownCards) {
                ShownCards.ALL -> cardPageRepository.findCardIdsOfSet(setId, pageable)
                ShownCards.NO_PICTURE -> cardPageRepository.findCardIdsWithoutPicture(setId, pageable)
                ShownCards.NO_PRICE -> cardPageRepository.findCardIdsWithoutPrice(setId, pageable)
            }
        return cardRowService.findRows(cardIds)
    }

    /** The numbers from 1 to the printed size that no card has, such as `5` and `40–52`. */
    fun findMissingNumbers(set: SetCounts): List<String> {
        val printed = set.counts.printed
        if (printed == 0L || set.counts.found == printed) {
            return emptyList()
        }
        val highest = minOf(printed, Int.MAX_VALUE.toLong()).toInt()
        val there =
            cardPageRepository
                .findNumbers(set.set.id, highest)
                .map { it.toLong() }
        return (listOf(0L) + there + (printed + 1))
            .zipWithNext()
            .filter { (before, after) -> after - before > 1 }
            .map { (before, after) ->
                if (after - before == 2L) "${before + 1}" else "${before + 1}–${after - 1}"
            }
    }

    /** Also one that is removed. */
    fun findCard(cardId: String): CardDetails? {
        val row =
            cardRowService
                .findRows(listOf(cardId))
                .firstOrNull() ?: return null
        val card = cardRepository.findByIdOrNull(cardId)!!
        val body = objectMapper.readTree(card.body)
        val pictures =
            cardImageRepository
                .findByIdCardIdIn(listOf(cardId))
                .sortedBy { it.getId().size }
                .map { describePicture(cardId, it) }
        val extra =
            objectMapper
                .readTree(card.details)
                .get("extra")
                ?.let { objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(it) }
        return CardDetails(
            card = row,
            set = catalogStatisticsService.findSetInfo(row.set)!!,
            names = body.findOtherNames(),
            facts = describeFacts(row, card, body),
            pictures = pictures,
            extra = extra,
        )
    }

    /** A chart for each version and source, of the days within [reach]. */
    fun drawCharts(
        cardId: String,
        reach: Reach,
    ): List<CardChart> {
        val newest = priceTotals.newestDays()
        val versions =
            priceChanges
                .ofCard(cardId, reach.from(newest.values.maxOrNull() ?: 0))
                .map { (key, points) -> VersionPoints(key.first, Origin(key.second, key.third), points) }
        return CardChart.drawAll(versions, newest)
    }

    private fun describeFacts(
        row: CardRow,
        card: Card,
        body: JsonNode,
    ): List<FactRow> {
        val facts =
            mapOf(
                "Id" to row.id,
                "Number" to row.number,
                "On the card" to row.printed,
                "Order in the set" to Format.number(card.position.toLong()),
                "Rarity" to body.findText("rarity"),
                "Category" to body.findText("category"),
                "Illustrator" to body.findText("illustrator"),
                "Another card has the same artwork" to sayYes(body, "reprinted"),
                "Has an anniversary stamp" to sayYes(body, "stamped"),
            )
        return facts.mapNotNull { (what, value) -> value?.ifEmpty { null }?.let { FactRow(what, it) } }
    }

    private fun sayYes(
        body: JsonNode,
        field: String,
    ): String? = if (body.get(field)?.asBoolean() == true) "Yes" else null

    private fun describePicture(
        cardId: String,
        image: CardImage,
    ): PictureRow =
        PictureRow(
            size = image.getId().size,
            address = PageAddresses.picture(cardId, image.getId().size, image.sha256),
            kind =
                image.contentType
                    .substringAfter('/')
                    .uppercase(),
            bytes = image.bytes.toLong(),
            width = image.width,
            height = image.height,
            isMade = image.isDerived,
            changed = image.updatedAt,
        )
}
