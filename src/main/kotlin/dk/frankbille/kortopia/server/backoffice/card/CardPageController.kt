package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.backoffice.CardGroup
import dk.frankbille.kortopia.server.backoffice.CatalogStatisticsService
import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.Notice
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.backoffice.QueryParameter
import dk.frankbille.kortopia.server.backoffice.Reach
import dk.frankbille.kortopia.server.backoffice.SetCounts
import dk.frankbille.kortopia.server.backoffice.Sorting
import dk.frankbille.kortopia.server.backoffice.sum
import dk.frankbille.kortopia.server.card.CardNotFoundException
import dk.frankbille.kortopia.server.card.CardSetNotFoundException
import dk.frankbille.kortopia.server.card.correction.CardCorrectionWriteService
import dk.frankbille.kortopia.server.card.correction.CorrectionInput
import dk.frankbille.kortopia.server.card.correction.CorrectionOutcome
import dk.frankbille.kortopia.server.card.correction.CorrectionOverwrittenException
import dk.frankbille.kortopia.server.card.correction.SubmittedField
import dk.frankbille.kortopia.server.card.isLanguage
import dk.frankbille.kortopia.server.card.joinCatalogId
import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.image.ImageSender
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView

/** More sets than this aren't shown above the cards that were found. */
private const val SETS_SHOWN = 10

/** A card can have a hundred versions, and each has a year of numbers. */
private const val CHARTS_SHOWN = 12

/** From the languages to a card. Only administrators get here, pictures included: see `SecurityConfiguration`. */
@Controller
@RequestMapping(PageAddresses.CARDS)
class CardPageController(
    private val cardPageService: CardPageService,
    private val cardCorrectionWriteService: CardCorrectionWriteService,
    private val catalogStatisticsService: CatalogStatisticsService,
    private val imageSender: ImageSender,
) {

    /** All languages, or what was searched for. */
    @GetMapping
    fun showCards(
        @RequestParam("q") typed: String?,
        @RequestParam language: String?,
        @RequestParam sort: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val sets = catalogStatisticsService.findSets()
        val setsByLanguage = sets.groupBy { it.set.language }
        val languages = setsByLanguage.keys.sortedBy(Format::language)
        val searchWords = SearchWords(typed.orEmpty())
        if (!searchWords.isEmpty) {
            val askedLanguage = language?.takeIf { it in setsByLanguage }
            val page = buildSearchPage(typed!!, searchWords, askedLanguage, languages, sets, request)
            return ModelAndView("backoffice/search", "page", page)
        }
        val sorting =
            Sorting(sort, "-cards") { PageAddresses.page(PageAddresses.CARDS, QueryParameter("sort", it)) }
        val groups =
            setsByLanguage.map { (tag, ofLanguage) ->
                buildGroup(Format.language(tag), PageAddresses.language(tag), ofLanguage, note = tag)
            }
        val page =
            CardsPage(
                isPreparing = cardPageService.isPreparing,
                languages = languages,
                sorting = sorting,
                groups = sorting.sorted(groups) { it },
                total = sets.map { it.counts }.sum(),
            )
        return ModelAndView("backoffice/cards", "page", page)
    }

    @GetMapping("/{language}")
    fun showLanguage(
        @PathVariable("language") language: String,
        @RequestParam series: String?,
        @RequestParam sort: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val all = if (isLanguage(language)) catalogStatisticsService.findSets(language) else emptyList()
        // Without a name: the sets that have no series.
        val sets = if (series == null) all else all.filter { it.set.series.orEmpty() == series }
        if (sets.isEmpty()) {
            throw if (series == null) NoSetsInLanguageException() else SeriesNotFoundException()
        }
        val here = PageAddresses.language(language)
        val sorting =
            Sorting(sort, "-released") {
                PageAddresses.page(here, QueryParameter("series", series), QueryParameter("sort", it))
            }
        val groups =
            all
                .groupBy { it.set.series.orEmpty() }
                .map { (name, ofSeries) ->
                    buildGroup(
                        name.ifEmpty { "Without a series" },
                        PageAddresses.series(language, name),
                        ofSeries,
                    )
                }
        val paging = Paging.of(request, sets.size.toLong())
        val page =
            LanguagePage(
                isPreparing = cardPageService.isPreparing,
                language = language,
                series = series,
                total = sets.map { it.counts }.sum(),
                sorting = sorting,
                groups = if (series == null) sorting.sorted(groups) { it } else null,
                sets =
                    sorting
                        .sorted(sets) { it.group }
                        .drop(paging.offset.toInt())
                        .take(paging.size)
                        .map { it.group },
                paging = paging,
            )
        return ModelAndView("backoffice/language", "page", page)
    }

    @GetMapping("/{language}/set/{set}")
    fun showSet(
        @PathVariable("language") language: String,
        @PathVariable("set") setPart: String,
        @RequestParam("show") shownKey: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val setId = joinCatalogId(language, setPart) ?: throw CardSetNotFoundException()
        val found = catalogStatisticsService.findSet(setId) ?: throw CardSetNotFoundException()
        val shownCards = ShownCards.entries.firstOrNull { it.key == shownKey } ?: ShownCards.ALL
        val counts = found.counts
        val totals =
            mapOf(
                ShownCards.ALL to counts.cards,
                ShownCards.NO_PICTURE to counts.withoutPicture,
                ShownCards.NO_PRICE to counts.withoutPrice,
            )
        val paging = Paging.of(request, totals.getValue(shownCards))
        val choices =
            ShownCards.entries.map {
                Choice(
                    title = it.title,
                    address = PageAddresses.page(found.set.address, QueryParameter("show", it.key)),
                    isHere = it == shownCards,
                    count = totals.getValue(it),
                )
            }
        val page =
            SetPage(
                isPreparing = cardPageService.isPreparing,
                set = found.set,
                counts = counts,
                missingNumbers = cardPageService.findMissingNumbers(found),
                choices = choices,
                paging = paging,
                cards = cardPageService.findCardsOfSet(found.set.id, shownCards, paging.toPageable()),
            )
        return ModelAndView("backoffice/set", "page", page)
    }

    @GetMapping("/{language}/card/{card}")
    fun showCard(
        @PathVariable("language") language: String,
        @PathVariable("card") cardPart: String,
        @RequestParam period: String?,
        @RequestParam done: String?,
    ): ModelAndView {
        val cardId = joinCatalogId(language, cardPart) ?: throw CardNotFoundException()
        return buildCardPage(cardId, period, Notice.findText(done))
    }

    /** Saves what the form on the card page says. A form that another administrator has overtaken is refused. */
    @PostMapping("/{language}/card/{card}/corrections")
    fun saveCorrections(
        @PathVariable("language") language: String,
        @PathVariable("card") cardPart: String,
        @RequestParam name: String,
        @RequestParam("original.name") originalName: String,
        @RequestParam("source.name") sourceName: String,
        @RequestParam number: String,
        @RequestParam("original.number") originalNumber: String,
        @RequestParam("source.number") sourceNumber: String,
        @RequestParam printed: String,
        @RequestParam("original.printed") originalPrinted: String,
        @RequestParam("source.printed") sourcePrinted: String,
        @RequestParam rarity: String,
        @RequestParam("original.rarity") originalRarity: String,
        @RequestParam("source.rarity") sourceRarity: String,
        @RequestParam illustrator: String,
        @RequestParam("original.illustrator") originalIllustrator: String,
        @RequestParam("source.illustrator") sourceIllustrator: String,
        @RequestParam category: String,
        @RequestParam("original.category") originalCategory: String,
        @RequestParam("source.category") sourceCategory: String,
        @RequestParam addVersion: String,
        @RequestParam("source.versions") sourceVersions: String,
        @RequestParam seen: Long,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): Any {
        val cardId = joinCatalogId(language, cardPart) ?: throw CardNotFoundException()
        val input =
            CorrectionInput(
                name = SubmittedField(name, originalName, sourceName),
                number = SubmittedField(number, originalNumber, sourceNumber),
                printed = SubmittedField(printed, originalPrinted, sourcePrinted),
                rarity = SubmittedField(rarity, originalRarity, sourceRarity),
                illustrator = SubmittedField(illustrator, originalIllustrator, sourceIllustrator),
                category = SubmittedField(category, originalCategory, sourceCategory),
                addVersion = addVersion,
                sourceVersions = sourceVersions,
                seen = seen,
            )
        val outcome =
            try {
                cardCorrectionWriteService.correct(administrator, cardId, input)
            } catch (overwritten: CorrectionOverwrittenException) {
                return buildCardPage(cardId, null, problem = overwritten.detail, status = HttpStatus.CONFLICT)
            }
        val notice =
            when (outcome) {
                CorrectionOutcome.CARD_CHANGED -> Notice.CARD_CORRECTED
                CorrectionOutcome.CARD_UNCHANGED -> Notice.CORRECTIONS_KEPT
                CorrectionOutcome.NOTHING_CHANGED -> Notice.NOTHING_CHANGED
            }
        return notice.redirectTo(PageAddresses.card(cardId))
    }

    /** Takes one correction back: a field, or one added version. */
    @PostMapping("/{language}/card/{card}/corrections/take-back")
    fun takeBackCorrection(
        @PathVariable("language") language: String,
        @PathVariable("card") cardPart: String,
        @RequestParam field: String,
        @RequestParam version: String?,
        @RequestParam seen: Long,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): Any {
        val cardId = joinCatalogId(language, cardPart) ?: throw CardNotFoundException()
        val outcome =
            try {
                cardCorrectionWriteService.takeBack(administrator, cardId, field, version?.ifEmpty { null }, seen)
            } catch (overwritten: CorrectionOverwrittenException) {
                return buildCardPage(cardId, null, problem = overwritten.detail, status = HttpStatus.CONFLICT)
            }
        val notice =
            if (outcome == CorrectionOutcome.CARD_CHANGED) Notice.CORRECTION_TAKEN_BACK else Notice.TAKEN_BACK_UNCHANGED
        return notice.redirectTo(PageAddresses.card(cardId))
    }

    private fun buildCardPage(
        cardId: String,
        period: String?,
        notice: String? = null,
        problem: String? = null,
        status: HttpStatus = HttpStatus.OK,
    ): ModelAndView {
        val details = cardPageService.findCard(cardId) ?: throw CardNotFoundException()
        val reach = Reach.of(period)
        val charts = cardPageService.drawCharts(details.card.id, reach)
        val page =
            CardPage(
                details = details,
                charts = charts.take(CHARTS_SHOWN),
                moreCharts = charts.size - CHARTS_SHOWN,
                reaches =
                    Reach.buildChoices(reach) {
                        PageAddresses.page(details.card.address, QueryParameter("period", it.key))
                    },
                notice = notice,
                problem = problem,
            )
        return ModelAndView("backoffice/card", "page", page).also { it.status = status }
    }

    /**
     * The app gets its pictures from the API, with its own key. A browser only has the cookie of the backoffice, so
     * they are here too, also those of removed cards.
     */
    @GetMapping("/{language}/card/{card}/{size}")
    fun sendPicture(
        @PathVariable("language") language: String,
        @PathVariable("card") cardPart: String,
        @PathVariable("size") size: String,
        @RequestParam("v") version: String?,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) = imageSender.send(
        language,
        cardPart,
        size,
        version,
        "private",
        isRemovedToo = true,
        request,
        response,
    )

    private fun buildSearchPage(
        typed: String,
        searchWords: SearchWords,
        language: String?,
        languages: List<String>,
        sets: List<SetCounts>,
        request: HttpServletRequest,
    ): SearchPage {
        val paging = Paging.of(request, cardPageService.countCardsFound(searchWords, language))
        val found =
            sets
                .filter { (set) ->
                    val texts = listOf(set.name, set.id, set.code) + set.names.map { it.name }
                    (language == null || set.language == language) && searchWords.isFoundIn(texts)
                }.sortedByDescending { it.set.released.orEmpty() }
        return SearchPage(
            isPreparing = cardPageService.isPreparing,
            languages = languages,
            typed = typed,
            language = language,
            sets = found.take(SETS_SHOWN),
            moreSets = found.size - SETS_SHOWN,
            paging = paging,
            cards = cardPageService.findCards(searchWords, language, paging.offset, paging.size),
        )
    }

    private fun buildGroup(
        name: String,
        address: String,
        sets: List<SetCounts>,
        note: String? = null,
    ): CardGroup =
        CardGroup(
            name = name,
            address = address,
            note = note,
            released = sets.mapNotNull { it.set.released }.maxOrNull(),
            counts = sets.map { it.counts }.sum(),
        )
}

class NoSetsInLanguageException :
    ErrorCodeException("There are no sets in that language", ErrorCode.NOT_FOUND, HttpStatus.NOT_FOUND)

class SeriesNotFoundException :
    ErrorCodeException("There is no such series", ErrorCode.NOT_FOUND, HttpStatus.NOT_FOUND)
