package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.CardPriceService
import dk.frankbille.kortopia.server.backoffice.CardRow
import dk.frankbille.kortopia.server.backoffice.CardRowService
import dk.frankbille.kortopia.server.backoffice.CatalogStatisticsService
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.GradeLabel
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Reach
import dk.frankbille.kortopia.server.backoffice.SetCounts
import dk.frankbille.kortopia.server.backoffice.findOtherNames
import dk.frankbille.kortopia.server.backoffice.findText
import dk.frankbille.kortopia.server.card.CORRECTABLE_FIELDS
import dk.frankbille.kortopia.server.card.Card
import dk.frankbille.kortopia.server.card.CardCorrection
import dk.frankbille.kortopia.server.card.CardCorrectionRepository
import dk.frankbille.kortopia.server.card.CardCorrectionService
import dk.frankbille.kortopia.server.card.CardRepository
import dk.frankbille.kortopia.server.card.CorrectedFields
import dk.frankbille.kortopia.server.card.index.CardIndexService
import dk.frankbille.kortopia.server.image.CardImage
import dk.frankbille.kortopia.server.image.CardImageRepository
import dk.frankbille.kortopia.server.portfolio.grading.GradingCompany
import dk.frankbille.kortopia.server.price.graded.GradedPriceSeries
import org.springframework.data.domain.Pageable
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode

/** What the pages about cards show. It only reads, without a transaction. */
@Service
class CardPageService(
    private val cardPageRepository: CardPageRepository,
    private val cardSearchRepository: CardSearchRepository,
    private val cardRepository: CardRepository,
    private val cardCorrectionRepository: CardCorrectionRepository,
    private val cardCorrectionService: CardCorrectionService,
    private val cardImageRepository: CardImageRepository,
    private val catalogStatisticsService: CatalogStatisticsService,
    private val cardRowService: CardRowService,
    private val cardIndexService: CardIndexService,
    private val cardPriceService: CardPriceService,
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
        val correction = cardCorrectionRepository.findByIdOrNull(cardId)
        val fields = correction?.let { CorrectedFields(objectMapper.readTree(it.fields) as ObjectNode) }
        val delivered = objectMapper.readTree(card.body) as ObjectNode
        val body = objectMapper.readTree(cardCorrectionService.effectiveBody(card.body, fields))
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
            corrections = describeCorrections(cardId, delivered, body as ObjectNode, fields, correction),
            gradedPrices = findGradedPrices(cardId),
        )
    }

    /** By version, and then in the order of the companies and their grades, with what this version doesn't know last. */
    private fun findGradedPrices(cardId: String): List<GradedPriceRow> =
        cardPageRepository
            .findGradedPrices(cardId)
            .sortedWith(
                compareBy<GradedPriceSeries> { it.version }
                    .thenBy { GradingCompany.find(it.company)?.ordinal ?: Int.MAX_VALUE }
                    .thenBy { it.company }
                    .thenBy { placeOfGrade(it) }
                    .thenBy { it.grade }
                    .thenBy { it.source }
                    .thenBy { it.currency },
            ).map {
                GradedPriceRow(
                    version = it.version,
                    grade = GradeLabel.write(it.company, it.grade),
                    source = it.source,
                    currency = it.currency,
                    day = it.day.toLong(),
                    market = it.market?.toLong(),
                    low = it.low?.toLong(),
                )
            }

    private fun placeOfGrade(series: GradedPriceSeries): Int =
        GradingCompany
            .find(series.company)
            ?.grades
            ?.indexOfFirst { it.code == series.grade }
            ?.takeIf { it >= 0 } ?: Int.MAX_VALUE

    /** The corrections of the card, as the section of the page shows them and the form sends them. */
    private fun describeCorrections(
        cardId: String,
        delivered: ObjectNode,
        effective: ObjectNode,
        fields: CorrectedFields?,
        correction: CardCorrection?,
    ): CardCorrections {
        val correctable =
            CORRECTABLE_FIELDS.map { field ->
                CorrectableField(
                    key = field,
                    title = CardCorrections.FIELD_TITLES.getValue(field),
                    value =
                        effective
                            .get(field)
                            ?.takeIf { !it.isNull }
                            ?.asString()
                            .orEmpty(),
                    delivered = delivered.get(field)?.takeIf { !it.isNull }?.asString(),
                    longest = CardCorrections.LONGEST_OF.getValue(field),
                )
            }
        val deliveredVersions =
            delivered
                .get("versions")
                ?.values()
                ?.map { it.asString() }
                .orEmpty()
        val rows =
            buildList {
                for (field in CORRECTABLE_FIELDS) {
                    if (fields?.has(field) == true) {
                        val deliveredNow = delivered.get(field)?.takeIf { !it.isNull }?.asString()
                        add(
                            CorrectionRow(
                                key = field,
                                version = null,
                                title = CardCorrections.FIELD_TITLES.getValue(field),
                                value = fields.value(field),
                                delivered = deliveredNow,
                                who = fields.who(field).orEmpty(),
                                at = fields.at(field) ?: 0L,
                                redundantNotice =
                                    if (fields.isRedundant(field, delivered)) {
                                        "The source says the same now, so this correction is no longer needed."
                                    } else {
                                        null
                                    },
                                sourceNotice =
                                    if (fields.isSourceChanged(field, delivered)) {
                                        "The source said ${quoted(fields.source(field))} when this was corrected, " +
                                            "and says ${quoted(deliveredNow)} now."
                                    } else {
                                        null
                                    },
                            ),
                        )
                    }
                }
                for (added in fields?.addedVersions().orEmpty()) {
                    add(
                        CorrectionRow(
                            key = "versions",
                            version = added.version,
                            title = "Version",
                            value = added.version,
                            delivered = deliveredVersions.joinToString(", ").ifEmpty { null },
                            who = added.who,
                            at = added.at,
                            redundantNotice =
                                if (added.version in deliveredVersions) {
                                    "The source has it now, so this addition is no longer needed."
                                } else {
                                    null
                                },
                            sourceNotice =
                                if (fields?.isSourceChanged(added, deliveredVersions) == true) {
                                    "The source had ${quoted(added.source?.joinToString(", "))} when this was added, " +
                                        "and has ${quoted(deliveredVersions.joinToString(", "))} now."
                                } else {
                                    null
                                },
                        ),
                    )
                }
            }
        return CardCorrections(
            fields = correctable,
            corrections = rows,
            deliveredVersions = deliveredVersions.joinToString(", "),
            deliveredVersionsJson = objectMapper.writeValueAsString(deliveredVersions),
            seen = correction?.revision ?: 0L,
            saveAddress = PageAddresses.cardCorrections(cardId),
            takeBackAddress = PageAddresses.cardCorrectionTakeBack(cardId),
            listAddress = PageAddresses.CORRECTIONS,
        )
    }

    /** A value as it is said in a sentence: nothing when there is none. */
    private fun quoted(value: String?): String = if (value.isNullOrEmpty()) "nothing" else "'$value'"

    /** A chart for each version and source, of the days within [reach]. */
    fun drawCharts(
        cardId: String,
        reach: Reach,
    ): List<CardChart> {
        val newest = cardPriceService.findNewestDays()
        val firstDay = reach.findFirstDay(newest.values.maxOrNull() ?: 0)
        return CardChart.drawAll(cardPriceService.findHistory(cardId, firstDay), newest)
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
