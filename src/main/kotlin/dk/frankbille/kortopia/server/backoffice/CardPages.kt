package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.catalog.Wanted
import dk.frankbille.kortopia.server.catalog.id
import dk.frankbille.kortopia.server.image.ImageSender
import dk.frankbille.kortopia.server.card.isLanguage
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

/** Something to choose between above a list, as an ordinary link. */
data class Choice(val title: String, val address: String, val here: Boolean, val count: Long? = null)

/** From the languages to a card. Only administrators get here, pictures included: see `SecurityConfiguration`. */
@Controller
@RequestMapping(PageAddresses.CARDS)
internal class CardPages(private val catalog: Catalog, private val images: ImageSender, private val changes: PriceChanges, private val prices: PriceTotals) {
    @ModelAttribute("preparing")
    fun preparing() = catalog.isPreparing

    /** All languages, or what was searched for. */
    @GetMapping
    fun languages(@RequestParam q: String?, @RequestParam language: String?, @RequestParam sort: String?, request: HttpServletRequest, model: Model): String {
        val sets = catalog.sets()
        val languages = sets.groupBy { it.set.language }
        model.addAttribute("languages", languages.keys.sortedBy(Format::language))
        val wanted = Wanted(q.orEmpty())
        if (!wanted.isEmpty) return search(q!!, wanted, language?.takeIf { it in languages }, sets, request, model)

        val sorting = Sorting(sort, "-cards") { PageAddresses.page(PageAddresses.CARDS, QueryParameter("sort", it)) }
        val groups = languages.map { (language, all) -> group(Format.language(language), PageAddresses.language(language), all, language) }
        model.addAttribute("sorting", sorting)
        model.addAttribute("groups", sorting.sorted(groups) { it })
        model.addAttribute("total", sets.map { it.counts }.sum())
        return "backoffice/cards"
    }

    private fun search(typed: String, wanted: Wanted, language: String?, sets: List<SetCounts>, request: HttpServletRequest, model: Model): String {
        val paging = Paging.of(request, catalog.countFound(wanted, language))
        val found = sets.filter { (set) ->
            (language == null || set.language == language) && wanted.isIn(set.name, set.id, set.code, *set.names.map { it.name }.toTypedArray())
        }.sortedByDescending { it.set.released.orEmpty() }
        model.addAttribute("q", typed)
        model.addAttribute("language", language)
        model.addAttribute("sets", found.take(SETS))
        model.addAttribute("moreSets", found.size - SETS)
        model.addAttribute("paging", paging)
        model.addAttribute("cards", catalog.find(wanted, language, paging.size, paging.offset))
        return "backoffice/search"
    }

    @GetMapping("/{language}")
    fun language(
        @PathVariable language: String, @RequestParam series: String?, @RequestParam sort: String?, request: HttpServletRequest, model: Model,
    ): String {
        val all = if (isLanguage(language)) catalog.sets(language) else emptyList()
        // Without a name: the sets that have no series.
        val sets = if (series == null) all else all.filter { it.set.series.orEmpty() == series }
        if (sets.isEmpty()) throw notFound(if (series == null) "There are no sets in that language" else "There is no such series")
        val here = PageAddresses.language(language)
        val sorting = Sorting(sort, "-released") { PageAddresses.page(here, QueryParameter("series", series), QueryParameter("sort", it)) }
        val groups = all.groupBy { it.set.series.orEmpty() }.map { (name, sets) -> group(name.ifEmpty { "Without a series" }, PageAddresses.series(language, name), sets) }
        val paging = Paging.of(request, sets.size.toLong())
        model.addAttribute("language", language)
        model.addAttribute("series", series)
        model.addAttribute("total", sets.map { it.counts }.sum())
        model.addAttribute("sorting", sorting)
        model.addAttribute("groups", if (series == null) sorting.sorted(groups) { it } else null)
        model.addAttribute("sets", sorting.sorted(sets) { it.group }.drop(paging.offset.toInt()).take(paging.size).map { it.group })
        model.addAttribute("paging", paging)
        return "backoffice/language"
    }

    private fun group(name: String, address: String, sets: List<SetCounts>, note: String? = null) =
        CardGroup(name, address, note, sets.mapNotNull { it.set.released }.maxOrNull(), sets.map { it.counts }.sum())

    @GetMapping("/{language}/set/{set}")
    fun set(@PathVariable language: String, @PathVariable set: String, @RequestParam show: String?, request: HttpServletRequest, model: Model): String {
        val found = catalog.set(id(language, set, "set")) ?: throw notFound("There is no such set")
        val only = Only.entries.firstOrNull { it.key == show } ?: Only.ALL
        val counts = found.counts
        val total = mapOf(Only.ALL to counts.cards, Only.NO_PICTURE to counts.withoutPicture, Only.NO_PRICE to counts.withoutPrice)
        val titles = mapOf(Only.ALL to "All", Only.NO_PICTURE to "Without a picture", Only.NO_PRICE to "Without a price")
        val paging = Paging.of(request, total.getValue(only))
        model.addAttribute("set", found.set)
        model.addAttribute("counts", counts)
        model.addAttribute("missingNumbers", catalog.missingNumbers(found))
        model.addAttribute("choices", Only.entries.map { Choice(titles.getValue(it), PageAddresses.page(found.set.address, QueryParameter("show", it.key)), it == only, total.getValue(it)) })
        model.addAttribute("paging", paging)
        model.addAttribute("cards", catalog.ofSet(found.set.id, only, paging.size, paging.offset))
        return "backoffice/set"
    }

    @GetMapping("/{language}/card/{card}")
    fun card(@PathVariable language: String, @PathVariable card: String, @RequestParam period: String?, model: Model): String {
        val found = catalog.card(id(language, card, "card")) ?: throw notFound("There is no such card")
        model.addAttribute("details", found)
        model.addAttribute("card", found.card)
        model.addAttribute("set", found.set)
        val reach = Reach.of(period)
        val newest = prices.newestDays()
        val charts = CardChart.of(changes.ofCard(found.card.id, reach.from(newest.values.maxOrNull() ?: 0)), newest)
        model.addAttribute("charts", charts.take(CHARTS))
        model.addAttribute("moreCharts", charts.size - CHARTS)
        model.addAttribute("reaches", Reach.choices(reach) { PageAddresses.page(found.card.address, QueryParameter("period", it.key)) })
        return "backoffice/card"
    }

    /** The app gets its pictures from the API, with its own key. A browser only has the cookie of the backoffice, so they are here too, also those of removed cards. */
    @GetMapping("/{language}/card/{card}/{size}")
    fun picture(
        @PathVariable language: String, @PathVariable card: String, @PathVariable size: String, @RequestParam v: String?, request: HttpServletRequest,
        response: HttpServletResponse,
    ) = images.send(language, card, size, v, "private", isRemovedToo = true, request, response)

    private companion object {
        /** More sets than this aren't shown above the cards that were found. */
        const val SETS = 10

        /** A card can have a hundred versions, and each has a year of numbers. */
        const val CHARTS = 12
    }
}
