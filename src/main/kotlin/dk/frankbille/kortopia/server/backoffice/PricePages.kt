package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.pricestatistics.JumpRule
import dk.frankbille.kortopia.server.portfolio.dayOf
import jakarta.servlet.http.HttpServletRequest
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/** How far back a chart or a list goes. The names are in the address. */
enum class Reach(val key: String?, val title: String, val days: Long?) {
    YEAR(null, "A year", 365), QUARTER("3-months", "3 months", 91), ALL("all", "All days", null);

    /** The first day of it. */
    fun from(last: Long): Long = if (days == null) 0 else last - days

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: YEAR
        fun choices(here: Reach, address: (Reach) -> String) = listOf(QUARTER, YEAR, ALL).map { Choice(it.title, address(it), it == here) }
    }
}

/** What came on the newest day in one language. */
data class NewestRow(val origin: Origin, val language: String, val day: Long, val totals: DayTotals, val tooFew: TooFew?)

/** Cards without a price in one language, counted as on the pages about what is missing. */
data class PricelessRow(val language: String, val cards: Long, val lost: Long, val never: Long, val standsOut: Long)

/** A day in a calendar. Without [day] it is outside the month, or there is nothing to say about it. */
data class CalendarDay(val number: Int?, val day: PriceDay?) {
    val style get() = when { day == null -> "off"; day.isMissing -> "none"; day.isPart -> "part"; else -> null }
}

data class CalendarMonth(val title: String, val weeks: List<List<CalendarDay>>)

/** A line in the list of days. [came] is what cards that got or lost a price did to the value. */
data class DayRow(val day: PriceDay, val came: Long?)

/** Prices: what came, what it adds up to, what changed the most, and what looks wrong. Whatever costs time to count is ready in `price_day`, see `PriceDayService`. */
@Controller
@RequestMapping(PageAddresses.PRICES)
class PricePages(private val totals: PriceTotals, private val changes: PriceChanges, private val catalog: CatalogStatisticsService, private val clock: Clock) {
    @ModelAttribute("left")
    fun left() = totals.left()

    /** What every page here can be asked for: the source, and the language. What isn't there becomes the first source, or all languages. */
    private inner class Asked(from: String?, language: String?, private val address: (Asked, String?, String?) -> String) {
        private val origins = totals.origins()
        val origin = origins.firstOrNull { it.key == from } ?: origins.firstOrNull()
        private val all = origin?.let { totals.of(it) }
        val language = language?.takeIf { all != null && it in all.languages }
        val days = if (this.language == null) all else totals.of(origin!!, this.language)

        fun addTo(model: Model) {
            model.addAttribute("days", days)
            model.addAttribute("origins", origins.takeIf { it.size > 1 }?.map { Choice(it.title, address(this, it.key, this.language), it == origin) })
            model.addAttribute(
                "languages",
                all?.languages?.takeIf { it.size > 1 }?.let { languages ->
                    listOf(Choice("All languages", address(this, origin!!.key, null), this.language == null)) +
                        languages.map { Choice(Format.language(it), address(this, origin.key, it), it == this.language) }
                },
            )
        }
    }

    // The overview ----------------------------------------------------------------------------------------------------

    @GetMapping
    fun overview(@RequestParam from: String?, @RequestParam language: String?, @RequestParam period: String?, model: Model): String {
        val reach = Reach.of(period)
        val asked = Asked(from, language) { _, origin, tongue -> PageAddresses.prices("", origin, tongue, QueryParameter("period", reach.key)) }
        asked.addTo(model)
        val newest = totals.origins().flatMap { origin ->
            val day = totals.of(origin).newest ?: return@flatMap emptyList()
            (day.byLanguage.keys + day.tooFew.map { it.language }).sortedBy(Format::language).map { one ->
                NewestRow(origin, one, day.day, day.byLanguage[one] ?: DayTotals(), day.tooFew.firstOrNull { it.language == one })
            }
        }
        model.addAttribute("newest", newest)
        model.addAttribute("faults", newest.maxOfOrNull { it.day }?.let { changes.countJumps(null, it) } ?: 0)
        model.addAttribute("reaches", Reach.choices(reach) { PageAddresses.prices("", asked.origin?.key, asked.language, QueryParameter("period", it.key)) })
        asked.days?.let { value(it, reach, model) }
        model.addAttribute("priceless", priceless())
        return "backoffice/prices"
    }

    private fun value(all: PriceDaysOf, reach: Reach, model: Model) {
        val last = all.newestWhole ?: return
        val until = all.days.last().day
        val shown = all.days.filter { it.day >= reach.from(until) }
        val whole = shown.filter { it.isWhole }
        val currency = all.origin.currency
        val first = shown.first().day
        model.addAttribute("last", last)
        model.addAttribute("currency", currency)
        model.addAttribute("periods", totals.periods(all))
        val which = if (all.language == null) "all cards" else "all ${Format.language(all.language)} cards"
        val title = "from ${Format.day(first)} to ${Format.day(until)}"
        val values = whole.associate { it.day to it.totals.value }
        model.addAttribute("valueChart", Chart.lines("What $which cost $title", first, until, listOf(ChartSeries("Value", "main", values)), shown.filterNot { it.isWhole }.map { it.day }, Format::scale))
        val counts = shown.filterNot { it.isMissing }.associate { it.day to it.totals.prices }
        model.addAttribute("countChart", Chart.bars("How many prices there were $title", first, until, counts, shown.filter { it.isMissing }.map { it.day }) { marks -> marks.map(Format::number) })
        model.addAttribute("numbers", shown.asReversed())
    }

    private fun priceless(): List<PricelessRow> = catalog.findSets().groupBy { it.set.language }.toSortedMap(compareBy(Format::language)).map { (language, sets) ->
        val counts = sets.map { it.counts }.sum()
        PricelessRow(language, counts.cards, counts.lost, counts.withoutPrice - counts.lost, Gap.of(language, Lack.PRICES, sets).standsOut)
    }.filter { it.cards > 0 }

    // Day by day ------------------------------------------------------------------------------------------------------

    @GetMapping("/days")
    fun days(@RequestParam from: String?, @RequestParam language: String?, @RequestParam year: String?, request: HttpServletRequest, model: Model): String {
        val asked = Asked(from, language) { _, origin, tongue -> PageAddresses.prices("/days", origin, tongue, QueryParameter("year", year)) }
        asked.addTo(model)
        val all = asked.days?.takeIf { it.days.isNotEmpty() } ?: return "backoffice/price-days"
        val years = all.days.map { LocalDate.ofEpochDay(it.day).year }.distinct().sortedDescending()
        val shown = years.firstOrNull { it.toString() == year } ?: years.first()
        val ofYear = all.days.filter { LocalDate.ofEpochDay(it.day).year == shown }
        val values = all.days.associateBy { it.day }
        val rows = ofYear.asReversed().map { day -> DayRow(day, day.totals.before?.let(values::get)?.let { day.totals.value - it.totals.value - day.totals.fromPrices }) }
        val paging = Paging.of(request, rows.size.toLong(), size = 31)
        model.addAttribute("years", years.map { Choice(it.toString(), PageAddresses.prices("/days", asked.origin!!.key, asked.language, QueryParameter("year", it.toString())), it == shown) })
        model.addAttribute("year", shown)
        model.addAttribute("troubles", all.troubles.filter { LocalDate.ofEpochDay(it.last).year == shown || LocalDate.ofEpochDay(it.first).year == shown })
        model.addAttribute("months", calendar(ofYear))
        model.addAttribute("currency", all.origin.currency)
        model.addAttribute("paging", paging)
        model.addAttribute("rows", rows.drop(paging.offset.toInt()).take(paging.size))
        return "backoffice/price-days"
    }

    /** Weeks begin on Monday. The newest month comes first. */
    private fun calendar(days: List<PriceDay>): List<CalendarMonth> {
        val byDay = days.associateBy { it.day }
        val last = YearMonth.from(LocalDate.ofEpochDay(days.last().day))
        return generateSequence(last) { it.minusMonths(1) }.takeWhile { it >= YearMonth.from(LocalDate.ofEpochDay(days.first().day)) }.map { month ->
            val outside = CalendarDay(null, null)
            val places = List(month.atDay(1).dayOfWeek.value - 1) { outside } + (1..month.lengthOfMonth()).map { CalendarDay(it, byDay[month.atDay(it).toEpochDay()]) }
            CalendarMonth(Format.month(month), places.chunked(7).map { it + List(7 - it.size) { outside } })
        }.toList()
    }

    // What changed ----------------------------------------------------------------------------------------------------

    @GetMapping("/changes")
    fun changes(
        @RequestParam from: String?, @RequestParam language: String?, @RequestParam since: String?, @RequestParam by: String?, @RequestParam least: String?, model: Model,
    ): String {
        val period = Since.entries.firstOrNull { it.key == since } ?: Since.DAY
        val inPercent = by == "percent"
        val atLeast = LEAST.firstOrNull { it.toString() == least } ?: 1L
        fun address(origin: String?, tongue: String?, since: Since = period, percent: Boolean = inPercent, amount: Long = atLeast) =
            PageAddresses.prices("/changes", origin, tongue, QueryParameter("since", since.key), QueryParameter("by", "percent".takeIf { percent }), QueryParameter("least", amount.toString().takeIf { amount != 1L }))
        val asked = Asked(from, language) { _, origin, tongue -> address(origin, tongue) }
        asked.addTo(model)
        val origin = asked.origin ?: return "backoffice/price-changes"
        fun here(since: Since = period, percent: Boolean = inPercent, amount: Long = atLeast) = address(origin.key, asked.language, since, percent, amount)
        model.addAttribute("sinces", Since.entries.map { Choice(it.title, here(since = it), it == period) })
        model.addAttribute("orders", listOf(Choice("By amount", here(percent = false), !inPercent), Choice("By percent", here(percent = true), inPercent)))
        model.addAttribute("leasts", LEAST.map { Choice(if (it == 0L) "All prices" else "From $it ${origin.currency}", here(amount = it), it == atLeast) })
        model.addAttribute("currency", origin.currency)
        // A day that came only in part has too few cards to compare with, so it is an earlier one.
        val day = asked.days?.newest
        val before = day?.let { asked.days.wholeBefore(it.day, period.days) }
        model.addAttribute("day", day)
        model.addAttribute("before", before)
        if (day != null && before != null) {
            fun moves(rises: Boolean) = changes.moves(origin, asked.language, before.day, day.day, rises, inPercent, atLeast * 100, SHOWN)
            model.addAttribute("rises", moves(true))
            model.addAttribute("falls", moves(false))
        }
        return "backoffice/price-changes"
    }

    enum class Since(val key: String?, val title: String, val days: Long) { DAY(null, "The day before", 1), WEEK("week", "A week", 7), MONTH("month", "A month", 30) }

    // What looks wrong ------------------------------------------------------------------------------------------------

    @GetMapping("/faults")
    fun faults(@RequestParam language: String?, @RequestParam period: String?, request: HttpServletRequest, model: Model): String {
        val month = period != "all"
        val tongues = totals.origins().flatMap { totals.of(it).languages }.distinct().sortedBy(Format::language)
        val tongue = language?.takeIf { it in tongues }
        val first = if (month) dayOf(clock.millis()) - 30 else 0
        fun address(all: Boolean, tongue: String?) = PageAddresses.page("${PageAddresses.PRICES}/faults", QueryParameter("period", "all".takeIf { all }), QueryParameter("language", tongue))
        val paging = Paging.of(request, changes.countJumps(tongue, first))
        model.addAttribute("reaches", listOf(Choice("The last 30 days", address(false, tongue), month), Choice("All days", address(true, tongue), !month)))
        model.addAttribute("languages", tongues.takeIf { it.size > 1 }?.let { listOf(Choice("All languages", address(!month, null), tongue == null)) + it.map { one -> Choice(Format.language(one), address(!month, one), one == tongue) } })
        model.addAttribute("times", JumpRule.TIMES)
        model.addAttribute("atLeast", Format.number(JumpRule.LOWEST_AMOUNT / 100L))
        model.addAttribute("paging", paging)
        model.addAttribute("jumps", changes.jumps(tongue, first, paging.size, paging.offset))
        return "backoffice/price-faults"
    }

    private companion object {
        /** In whole euro, or whatever the prices are in. */
        val LEAST = listOf(0L, 1L, 5L, 20L)
        const val SHOWN = 25
    }
}
