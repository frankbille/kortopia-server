package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.portfolio.ZONE
import dk.frankbille.kortopia.server.web.notFound
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/** One language on the page with everything that is missing. */
data class MissingRow(val language: String, val pictures: Gap, val prices: Gap, val emptySets: Long, val removed: Long)

/** The lists. The names are in the address. */
enum class Kind(val key: String, val title: String, val lack: Lack?) {
    PICTURES("pictures", "Cards without a picture", Lack.PICTURES), PRICES("prices", "Cards without a price", Lack.PRICES),
    EMPTY_SETS("sets", "Sets without cards", null), REMOVED("removed", "Removed cards", null),
}

/** What is missing, in one place. Each list can be downloaded as it is shown, but with all its lines. */
@Controller
@RequestMapping(To.MISSING)
class MissingPages(private val catalog: Catalog, private val db: Database, private val clock: Clock) {
    @ModelAttribute("preparing")
    fun preparing() = false // nothing here needs the index

    @GetMapping
    fun missing(model: Model): String {
        val sets = catalog.sets()
        val removed = catalog.countRemoved()
        val byLanguage = sets.groupBy { it.set.language }
        val rows = (byLanguage.keys + removed.keys).sortedBy(Format::language).map { language ->
            val all = byLanguage[language].orEmpty()
            MissingRow(language, gap(language, Lack.PICTURES, all), gap(language, Lack.PRICES, all), all.count { it.counts.cards == 0L }.toLong(), removed[language] ?: 0)
        }
        model.addAttribute("rows", rows)
        return "backoffice/missing"
    }

    /** What was asked for: a [kind] of list, and which part of it. The page and the file show the same. */
    private inner class Listing(kind: String, show: String?, language: String?) {
        val kind = Kind.entries.firstOrNull { it.key == kind } ?: throw notFound("There is no such list")
        val lack = this.kind.lack
        val show = if (lack == null) Show.ALL else Show.entries.firstOrNull { it.key == show } ?: Show.STANDS_OUT
        val all = catalog.sets()
        private val removed = if (this.kind == Kind.REMOVED) catalog.countRemoved() else emptyMap()
        val languages = (all.map { it.set.language } + removed.keys).distinct().sortedBy(Format::language)
        val language = language?.takeIf { it in languages }
        val gaps = lack?.let { lack -> languages.map { language -> gap(language, lack, all.filter { it.set.language == language }) } }.orEmpty()
        val isSets = this.kind == Kind.EMPTY_SETS || this.show == Show.WHOLE_SETS

        /** The languages where no card has it. They are only shown when one asks for that language. */
        val nowhere = if (this.show == Show.WHOLE_SETS) gaps.filter { it.nowhere && it.wholeSets > 0 && it.language != this.language } else emptyList()

        fun count(language: String, show: Show = this.show): Long {
            val gap = gaps.firstOrNull { it.language == language }
            return when {
                kind == Kind.REMOVED -> removed[language] ?: 0
                gap == null -> all.count { it.set.language == language && it.counts.cards == 0L }.toLong()
                show == Show.STANDS_OUT -> gap.standsOut
                show == Show.WHOLE_SETS -> gap.wholeSets
                else -> gap.all
            }
        }

        fun count(show: Show = this.show): Long = when (val language = language) {
            null -> gaps.filter { it.nowhere && show == Show.WHOLE_SETS }.map { it.language }.let { left -> languages.filter { it !in left }.sumOf { count(it, show) } }
            else -> count(language, show)
        }

        /** Newest first, so a set that has just come is on top. */
        val sets: List<SetCounts> by lazy {
            val left = nowhere.map { it.language }
            all.filter { language == null || it.set.language == language }
                .filter { if (lack == null) it.counts.cards == 0L else it.counts.cards > 0 && lack.has(it.counts) == 0L && (language != null || it.set.language !in left) }
                .sortedWith(compareByDescending<SetCounts> { it.set.released.orEmpty() }.thenBy { it.set.id })
        }

        val cards: Condition get() = (if (lack == null) Condition("c.removed = TRUE") else lacking(db, lack, show, all)).inLanguage(language)

        fun address(show: Show = this.show, language: String? = this.language, file: Boolean = false) =
            To.page("${To.MISSING}/${kind.key}" + if (file) "/csv" else "", "show" to show.key.takeIf { lack != null }, "language" to language)

        val explanation = when {
            this.kind == Kind.EMPTY_SETS -> "Sets that no card is in."
            this.kind == Kind.REMOVED -> "Cards that were here and have been removed. They come back when they are delivered again."
            this.show == Show.WHOLE_SETS -> "Sets where no card has a ${lack!!.what}."
            this.show == Show.ALL -> "Every card without a ${lack!!.what}."
            lack == Lack.PICTURES -> "Cards without a picture, in sets where other cards have one."
            else -> "Cards that had a price and no longer have one, and then cards that never had one, in sets where other cards do."
        }
    }

    @GetMapping("/{kind}")
    fun list(@PathVariable kind: String, @RequestParam show: String?, @RequestParam language: String?, request: HttpServletRequest, model: Model): String {
        val list = Listing(kind, show, language)
        val paging = Paging.of(request, list.count())
        model.addAttribute("list", list.kind)
        model.addAttribute("explanation", list.explanation)
        if (list.lack != null) {
            val titles = mapOf(Show.STANDS_OUT to "Stands out", Show.WHOLE_SETS to "Whole sets", Show.ALL to "All cards")
            model.addAttribute("shows", Show.entries.map { Choice(titles.getValue(it), list.address(show = it), it == list.show, list.count(it)) })
        }
        val languages = listOf(Choice("All languages", list.address(language = null), list.language == null)) +
            list.languages.map { Choice(Format.language(it), list.address(language = it), it == list.language, list.count(it)) }
        model.addAttribute("languages", languages)
        model.addAttribute("nowhere", list.nowhere.map { Choice(Format.language(it.language), list.address(language = it.language), false, it.wholeSets) })
        model.addAttribute("file", list.address(file = true))
        model.addAttribute("paging", paging)
        if (list.isSets) {
            model.addAttribute("sets", list.sets.drop(paging.offset.toInt()).take(paging.size))
            return "backoffice/missing-sets"
        }
        val cards = catalog.lacking(list.cards, list.kind == Kind.PRICES, paging.size, paging.offset)
        model.addAttribute("cards", cards)
        model.addAttribute("lastPriced", if (list.kind == Kind.PRICES) catalog.lastPriced(cards) else null)
        return "backoffice/missing-cards"
    }

    @GetMapping("/{kind}/csv")
    fun file(@PathVariable kind: String, @RequestParam show: String?, @RequestParam language: String?, response: HttpServletResponse) {
        val list = Listing(kind, show, language)
        val name = listOfNotNull("kortopia-missing", list.kind.key, list.show.key.takeIf { list.lack != null }, list.language, today()).joinToString("-")
        Csv.send(response, name) { csv ->
            if (list.isSets) {
                csv.line("Id", "Language", "Name", "Series", "Released", "Printed size", "Cards", "Last changed")
                for ((set, counts) in list.sets) {
                    csv.line(set.id, Format.language(set.language), set.name, set.series, set.released, set.official, counts.cards, dayOf(set.changed))
                }
            } else {
                csv.line("Id", "Language", "Set id", "Set", "Number", "Name", "Linked to", if (list.kind == Kind.REMOVED) "Removed" else "Last changed")
                catalog.eachLacking(list.cards, list.kind == Kind.PRICES) {
                    csv.line(
                        it.id, Format.language(it.language), it.set, it.setName, it.number, it.name, it.references.map(CardReference::text).distinct().joinToString(" "),
                        dayOf(it.changed),
                    )
                }
            }
        }
    }

    private fun today() = LocalDate.ofInstant(clock.instant(), ZONE)

    private fun dayOf(millis: Long) = LocalDate.ofInstant(Instant.ofEpochMilli(millis), ZONE)
}
