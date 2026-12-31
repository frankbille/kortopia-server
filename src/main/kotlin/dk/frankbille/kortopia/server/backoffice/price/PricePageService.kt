package dk.frankbille.kortopia.server.backoffice.price

import dk.frankbille.kortopia.server.backoffice.CatalogStatisticsService
import dk.frankbille.kortopia.server.backoffice.Chart
import dk.frankbille.kortopia.server.backoffice.ChartSeries
import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.DayTotals
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.Gap
import dk.frankbille.kortopia.server.backoffice.Lack
import dk.frankbille.kortopia.server.backoffice.Origin
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import dk.frankbille.kortopia.server.backoffice.PriceDay
import dk.frankbille.kortopia.server.backoffice.PriceDays
import dk.frankbille.kortopia.server.backoffice.PriceTotalsService
import dk.frankbille.kortopia.server.backoffice.QueryParameter
import dk.frankbille.kortopia.server.backoffice.Reach
import dk.frankbille.kortopia.server.backoffice.sum
import dk.frankbille.kortopia.server.card.CardCorrectionService
import dk.frankbille.kortopia.server.portfolio.value.dayOf
import dk.frankbille.kortopia.server.price.statistics.JumpRule
import dk.frankbille.kortopia.server.price.statistics.PriceDayWorkRepository
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/** In whole euro, or whatever the prices are in. */
private val LEAST_CHOICES = listOf(0L, 1L, 5L, 20L)
private const val USUAL_LEAST = 1L
private const val HUNDREDTHS = 100

/** How many rises and falls are shown. */
private const val MOVES_SHOWN = 25

private const val DAYS_ON_A_PAGE = 31
private const val DAYS_IN_A_WEEK = 7

/** How far back the list of faults goes, unless all days are asked for. */
private const val DAYS_OF_RECENT_FAULTS = 30L

/** What the last whole day is compared with, by name and by how many days before at least. */
private val PERIODS =
    listOf(
        NamedAge("The day before", 1),
        NamedAge("A week", 7),
        NamedAge("A month", 30),
        NamedAge("A year", 365),
    )

private data class NamedAge(
    val title: String,
    val days: Long,
)

private data class ComparedDay(
    val title: String,
    val day: PriceDay,
)

/**
 * Prices: what came, what it adds up to, what changed the most, and what looks wrong. Whatever costs time to count is
 * ready in `price_day`, see `PriceDayService`.
 */
@Service
class PricePageService(
    private val priceTotalsService: PriceTotalsService,
    private val priceMoveRepository: PriceMoveRepository,
    private val priceJumpListRepository: PriceJumpListRepository,
    private val priceDayWorkRepository: PriceDayWorkRepository,
    private val catalogStatisticsService: CatalogStatisticsService,
    private val cardCorrectionService: CardCorrectionService,
    private val json: ObjectMapper,
    private val clock: Clock,
) {

    fun describeOverview(
        from: String?,
        language: String?,
        period: String?,
    ): PriceOverviewPage {
        val reach = Reach.of(period)
        val selection = select(from, language)
        val newest = findNewestRows()
        return PriceOverviewPage(
            left = priceDayWorkRepository.countNotWorkedOut(),
            choices =
                buildSourceChoices(selection) { origin, tongue ->
                    PageAddresses.prices("", origin, tongue, QueryParameter("period", reach.key))
                },
            newest = newest,
            faults = newest.maxOfOrNull { it.day }?.let { countJumps(null, it) } ?: 0,
            reaches =
                Reach.buildChoices(reach) {
                    PageAddresses.prices(
                        "",
                        selection.origin?.key,
                        selection.language,
                        QueryParameter("period", it.key),
                    )
                },
            value = selection.days?.let { describeValue(it, reach) },
            priceless = findPriceless(),
        )
    }

    /** @param buildPaging for a list of so many, so many at a time */
    fun describeDays(
        from: String?,
        language: String?,
        year: String?,
        buildPaging: (total: Long, size: Int) -> Paging,
    ): PriceDaysPage {
        val selection = select(from, language)
        val choices =
            buildSourceChoices(selection) { origin, tongue ->
                PageAddresses.prices("/days", origin, tongue, QueryParameter("year", year))
            }
        val all = selection.days?.takeIf { it.days.isNotEmpty() }
        return PriceDaysPage(
            left = priceDayWorkRepository.countNotWorkedOut(),
            choices = choices,
            shown = all?.let { describeYear(it, selection, year, buildPaging) },
        )
    }

    fun describeChanges(
        from: String?,
        language: String?,
        since: String?,
        by: String?,
        least: String?,
    ): PriceChangesPage {
        val request =
            ComparisonRequest(
                since = Since.entries.firstOrNull { it.key == since } ?: Since.DAY,
                isInPercent = by == "percent",
                atLeast = LEAST_CHOICES.firstOrNull { it.toString() == least } ?: USUAL_LEAST,
            )
        val selection = select(from, language)
        return PriceChangesPage(
            left = priceDayWorkRepository.countNotWorkedOut(),
            choices =
                buildSourceChoices(selection) { origin, tongue ->
                    buildChangesAddress(origin, tongue, request)
                },
            comparison = selection.origin?.let { compare(it, selection, request) },
        )
    }

    fun describeFaults(
        language: String?,
        period: String?,
        buildPaging: (total: Long) -> Paging,
    ): PriceFaultsPage {
        val isMonth = period != "all"
        val languages =
            priceTotalsService
                .findOrigins()
                .flatMap { priceTotalsService.findDays(it).languages }
                .distinct()
                .sortedBy(Format::language)
        val selected = language?.takeIf { it in languages }
        val firstDay = if (isMonth) dayOf(clock.millis()) - DAYS_OF_RECENT_FAULTS else 0
        val paging = buildPaging(countJumps(selected, firstDay))
        return PriceFaultsPage(
            left = priceDayWorkRepository.countNotWorkedOut(),
            reaches =
                listOf(
                    Choice("The last 30 days", buildFaultsAddress(false, selected), isMonth),
                    Choice("All days", buildFaultsAddress(true, selected), !isMonth),
                ),
            languages =
                languages
                    .takeIf { it.size > 1 }
                    ?.let { buildLanguageChoices(it, selected) { tongue -> buildFaultsAddress(!isMonth, tongue) } },
            times = JumpRule.TIMES,
            atLeast = Format.number(JumpRule.LOWEST_AMOUNT / HUNDREDTHS.toLong()),
            paging = paging,
            jumps = findJumps(selected, firstDay, paging),
        )
    }

    private fun select(
        from: String?,
        language: String?,
    ): PriceSelection {
        val origins = priceTotalsService.findOrigins()
        val origin = origins.firstOrNull { it.key == from } ?: origins.firstOrNull()
        val all = origin?.let { priceTotalsService.findDays(it) }
        val selected = language?.takeIf { all != null && it in all.languages }
        val days = if (selected == null) all else priceTotalsService.findDays(origin!!, selected)
        return PriceSelection(origins, origin, selected, all?.languages.orEmpty(), days)
    }

    private fun buildSourceChoices(
        selection: PriceSelection,
        buildAddress: (origin: String?, language: String?) -> String,
    ) = SourceChoices(
        origins =
            selection
                .origins
                .takeIf { it.size > 1 }
                ?.map { Choice(it.title, buildAddress(it.key, selection.language), it == selection.origin) },
        languages =
            selection
                .languages
                .takeIf { it.size > 1 }
                ?.let { languages ->
                    buildLanguageChoices(languages, selection.language) {
                        buildAddress(selection.origin!!.key, it)
                    }
                },
    )

    private fun buildLanguageChoices(
        languages: List<String>,
        selected: String?,
        buildAddress: (String?) -> String,
    ): List<Choice> =
        listOf(Choice("All languages", buildAddress(null), selected == null)) +
            languages.map { Choice(Format.language(it), buildAddress(it), it == selected) }

    private fun findNewestRows(): List<NewestRow> =
        priceTotalsService.findOrigins().flatMap { origin ->
            val day = priceTotalsService.findDays(origin).newest ?: return@flatMap emptyList()
            (day.byLanguage.keys + day.tooFew.map { it.language })
                .sortedBy(Format::language)
                .map { language ->
                    NewestRow(
                        origin = origin,
                        language = language,
                        day = day.day,
                        totals = day.byLanguage[language] ?: DayTotals(),
                        tooFew = day.tooFew.firstOrNull { it.language == language },
                    )
                }
        }

    private fun describeValue(
        all: PriceDays,
        reach: Reach,
    ): ValueHistory? {
        val last = all.newestWhole ?: return null
        val until = all.days.last().day
        val shown = all.days.filter { it.day >= reach.findFirstDay(until) }
        val whole = shown.filter { it.isWhole }
        val first = shown.first().day
        val which = all.language?.let { "all ${Format.language(it)} cards" } ?: "all cards"
        val title = "from ${Format.day(first)} to ${Format.day(until)}"
        val values = whole.associate { it.day to it.totals.value }
        val counts = shown.filterNot { it.isMissing }.associate { it.day to it.totals.prices }
        return ValueHistory(
            last = last,
            isLastOlderThanNewest = all.newest!!.day > last.day,
            currency = all.origin.currency,
            periods = findPeriods(all),
            valueChart =
                Chart.lines(
                    "What $which cost $title",
                    first,
                    until,
                    listOf(ChartSeries("Value", "main", values)),
                    shown.filterNot { it.isWhole }.map { it.day },
                    Format::scale,
                ),
            countChart =
                Chart.bars(
                    "How many prices there were $title",
                    first,
                    until,
                    counts,
                    shown.filter { it.isMissing }.map { it.day },
                ) { marks -> marks.map(Format::number) },
            numbers = shown.asReversed(),
        )
    }

    /**
     * The two days themselves are compared, by the cards that have a price on both. To add up the days between them
     * would be faster and nearly the same, but where one of those is only a part, what rose over it would seem to be
     * prices that went and came.
     */
    private fun findPeriods(all: PriceDays): List<PeriodRow> {
        val now = all.newestWhole ?: return emptyList()
        val compared = findComparedDays(all, now)
        if (compared.isEmpty()) {
            return emptyList()
        }
        val fromPrices =
            priceMoveRepository
                .sumChangesSince(
                    day = now.day.toInt(),
                    earlierDays = compared.map { it.day.day.toInt() }.distinct(),
                    source = all.origin.source,
                    currency = all.origin.currency,
                    isAnyLanguage = all.language == null,
                    language = all.language.orEmpty(),
                ).associate { it.day.toLong() to (it.fromPrices ?: 0) }
        return compared.map { (title, day) ->
            PeriodRow(
                title = title,
                from = day.day,
                before = day.totals.value,
                change = now.totals.value - day.totals.value,
                fromPrices = fromPrices[day.day] ?: 0,
            )
        }
    }

    private fun findComparedDays(
        all: PriceDays,
        now: PriceDay,
    ): List<ComparedDay> {
        val ofAge =
            PERIODS.mapNotNull { period ->
                all.findWholeDayBefore(now.day, period.days)?.let { ComparedDay(period.title, it) }
            }
        val first = ComparedDay("All days", all.days.first { it.isWhole })
        return (ofAge + first).filter { it.day.day < now.day }
    }

    private fun findPriceless(): List<PricelessRow> =
        catalogStatisticsService
            .findSets()
            .groupBy { it.set.language }
            .toSortedMap(compareBy(Format::language))
            .map { (language, sets) ->
                val counts = sets.map { it.counts }.sum()
                PricelessRow(
                    language = language,
                    cards = counts.cards,
                    lost = counts.lost,
                    never = counts.withoutPrice - counts.lost,
                    standsOut = Gap.of(language, Lack.PRICES, sets).standsOut,
                )
            }.filter { it.cards > 0 }

    private fun describeYear(
        all: PriceDays,
        selection: PriceSelection,
        year: String?,
        buildPaging: (total: Long, size: Int) -> Paging,
    ): YearOfDays {
        val years =
            all
                .days
                .map { findYear(it.day) }
                .distinct()
                .sortedDescending()
        val shown = years.firstOrNull { it.toString() == year } ?: years.first()
        val ofYear = all.days.filter { findYear(it.day) == shown }
        val byDay = all.days.associateBy { it.day }
        val rows =
            ofYear.asReversed().map { day ->
                val before = day.totals.before?.let(byDay::get)
                val came = before?.let { day.totals.value - it.totals.value - day.totals.fromPrices }
                DayRow(day, came)
            }
        val paging = buildPaging(rows.size.toLong(), DAYS_ON_A_PAGE)
        return YearOfDays(
            years =
                years.map {
                    val address =
                        PageAddresses.prices(
                            "/days",
                            selection.origin!!.key,
                            selection.language,
                            QueryParameter("year", it.toString()),
                        )
                    Choice(it.toString(), address, it == shown)
                },
            year = shown,
            troubles = findTroubles(all).filter { findYear(it.last) == shown || findYear(it.first) == shown },
            months = buildCalendar(ofYear),
            currency = all.origin.currency,
            paging = paging,
            rows = rows.drop(paging.offset.toInt()).take(paging.size),
        )
    }

    private fun findYear(day: Long): Int = LocalDate.ofEpochDay(day).year

    /** Newest first. */
    private fun findTroubles(all: PriceDays): List<Trouble> {
        val found = ArrayList<Trouble>()
        for (day in all.days.filterNot { it.isWhole }) {
            val last = found.lastOrNull()
            if (last != null && day.isMissing && last.day.isMissing && day.day == last.last + 1) {
                found[found.size - 1] = last.copy(last = day.day)
            } else {
                found += Trouble(day.day, day.day, day)
            }
        }
        return found.asReversed()
    }

    /** Weeks begin on Monday. The newest month comes first. */
    private fun buildCalendar(days: List<PriceDay>): List<CalendarMonth> {
        val byDay = days.associateBy { it.day }
        val firstMonth = YearMonth.from(LocalDate.ofEpochDay(days.first().day))
        val lastMonth = YearMonth.from(LocalDate.ofEpochDay(days.last().day))
        return generateSequence(lastMonth) { it.minusMonths(1) }
            .takeWhile { it >= firstMonth }
            .map { buildMonth(it, byDay) }
            .toList()
    }

    private fun buildMonth(
        month: YearMonth,
        byDay: Map<Long, PriceDay>,
    ): CalendarMonth {
        val outside = CalendarDay(null, null)
        val before = List(month.atDay(1).dayOfWeek.value - 1) { outside }
        val within = (1..month.lengthOfMonth()).map { CalendarDay(it, byDay[month.atDay(it).toEpochDay()]) }
        val weeks =
            (before + within)
                .chunked(DAYS_IN_A_WEEK)
                .map { week -> week + List(DAYS_IN_A_WEEK - week.size) { outside } }
        return CalendarMonth(Format.month(month), weeks)
    }

    private fun buildChangesAddress(
        origin: String?,
        language: String?,
        request: ComparisonRequest,
    ): String =
        PageAddresses.prices(
            "/changes",
            origin,
            language,
            QueryParameter("since", request.since.key),
            QueryParameter("by", "percent".takeIf { request.isInPercent }),
            QueryParameter("least", request.atLeast.toString().takeIf { request.atLeast != USUAL_LEAST }),
        )

    private fun compare(
        origin: Origin,
        selection: PriceSelection,
        request: ComparisonRequest,
    ): Comparison {
        fun buildHere(other: ComparisonRequest) = buildChangesAddress(origin.key, selection.language, other)
        // A day that came only in part has too few cards to compare with, so it is an earlier one.
        val day = selection.days?.newest
        val before = day?.let { selection.days.findWholeDayBefore(it.day, request.since.days) }

        fun findMoves(isRises: Boolean): List<MoveRow> =
            if (day == null || before == null) {
                emptyList()
            } else {
                findMoves(origin, selection.language, before.day, day.day, request, isRises)
            }

        return Comparison(
            sinces =
                Since.entries.map {
                    Choice(it.title, buildHere(request.copy(since = it)), it == request.since)
                },
            orders =
                listOf(
                    Choice("By amount", buildHere(request.copy(isInPercent = false)), !request.isInPercent),
                    Choice("By percent", buildHere(request.copy(isInPercent = true)), request.isInPercent),
                ),
            leasts =
                LEAST_CHOICES.map {
                    Choice(
                        if (it == 0L) "All prices" else "From $it ${origin.currency}",
                        buildHere(request.copy(atLeast = it)),
                        it == request.atLeast,
                    )
                },
            currency = origin.currency,
            day = day,
            before = before,
            rises = findMoves(true),
            falls = findMoves(false),
        )
    }

    /**
     * The usual prices of two days side by side, of all cards that have one on both. The lowest offer isn't used, as it
     * is what one person asks.
     */
    private fun findMoves(
        origin: Origin,
        language: String?,
        dayBefore: Long,
        day: Long,
        request: ComparisonRequest,
        isRises: Boolean,
    ): List<MoveRow> {
        val find =
            when {
                isRises && request.isInPercent -> priceMoveRepository::findRisesByPercent
                isRises -> priceMoveRepository::findRisesByAmount
                request.isInPercent -> priceMoveRepository::findFallsByPercent
                else -> priceMoveRepository::findFallsByAmount
            }
        val moves =
            find(
                dayBefore.toInt(),
                day.toInt(),
                origin.source,
                origin.currency,
                language == null,
                language.orEmpty(),
                (request.atLeast * HUNDREDTHS).toInt(),
                Limit.of(MOVES_SHOWN),
            )
        val names = findCardNames(moves.map { it.cardId })
        return moves.map { move ->
            MoveRow(
                card = names.getValue(move.cardId).copy(version = move.version),
                before = move.before.toLong(),
                now = move.now.toLong(),
            )
        }
    }

    /** By card, without a version. */
    private fun findCardNames(cardIds: List<String>): Map<String, PricedCard> {
        if (cardIds.isEmpty()) {
            return emptyMap()
        }
        val corrections = cardCorrectionService.findFor(cardIds.distinct().toTypedArray())
        return priceMoveRepository
            .findCardBodies(cardIds.distinct())
            .associate { bodies ->
                val card =
                    json.readTree(
                        cardCorrectionService.effectiveBody(bodies.cardId, bodies.cardBody, corrections),
                    )
                bodies.cardId to
                    PricedCard(
                        id = bodies.cardId,
                        name = card.get("name")?.asString().orEmpty(),
                        number = card.get("number")?.asString().orEmpty(),
                        setName =
                            json
                                .readTree(bodies.setBody)
                                .get("name")
                                ?.asString()
                                .orEmpty(),
                        version = "",
                    )
            }
    }

    private fun countJumps(
        language: String?,
        firstDay: Long,
    ): Long = priceJumpListRepository.countFrom(firstDay.toInt(), language == null, language.orEmpty())

    /** From [firstDay], newest first. */
    private fun findJumps(
        language: String?,
        firstDay: Long,
        paging: Paging,
    ): List<JumpRow> {
        val found =
            priceJumpListRepository.findFrom(
                firstDay = firstDay.toInt(),
                isAnyLanguage = language == null,
                language = language.orEmpty(),
                pageable = paging.toPageable(),
            )
        if (found.isEmpty()) {
            return emptyList()
        }
        val names = findCardNames(found.map { it.cardId })
        val ofSeries =
            priceJumpListRepository
                .findOfSeries(found.map { it.seriesId }.distinct())
                .groupBy { it.seriesId }
        return found.map { jump ->
            val others = ofSeries[jump.seriesId].orEmpty()
            val earlier = others.lastOrNull { it.day < jump.day }
            val later = others.firstOrNull { it.day > jump.day }
            val before = jump.amountBefore.toLong()
            val after = jump.amount.toLong()
            JumpRow(
                card = names.getValue(jump.cardId).copy(version = jump.version),
                origin = Origin(jump.source, jump.currency),
                dayBefore = jump.dayBefore.toLong(),
                before = before,
                isOfferBefore = jump.isOfferBefore,
                day = jump.day.toLong(),
                after = after,
                isOffer = jump.isOffer,
                now = jump.latest?.toLong(),
                cameBackOn = later?.takeUnless { JumpRule.isJump(before, it.amount.toLong()) }?.day?.toLong(),
                isBack = earlier?.let { !JumpRule.isJump(it.amountBefore.toLong(), after) } ?: false,
            )
        }
    }

    private fun buildFaultsAddress(
        isAllDays: Boolean,
        language: String?,
    ): String =
        PageAddresses.page(
            "${PageAddresses.PRICES}/faults",
            QueryParameter("period", "all".takeIf { isAllDays }),
            QueryParameter("language", language),
        )
}
