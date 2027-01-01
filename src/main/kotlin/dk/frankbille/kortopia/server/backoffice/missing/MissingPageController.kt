package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.CardReference
import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Csv
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.Paging
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import java.time.Clock

/** What is missing, in one place. Each list can be downloaded as it is shown, but with all its lines. */
@Controller
@RequestMapping(PageAddresses.MISSING)
class MissingPageController(
    private val missingPageService: MissingPageService,
    private val gradedMissingPageService: GradedMissingPageService,
    private val clock: Clock,
) {

    @GetMapping
    fun showMissing(): ModelAndView {
        val page = MissingPage(missingPageService.findRows(), gradedMissingPageService.findCards().size.toLong())
        return ModelAndView("backoffice/missing", "page", page)
    }

    @GetMapping("/{kind}")
    fun showList(
        @PathVariable("kind") listKey: String,
        @RequestParam("show") selectionKey: String?,
        @RequestParam language: String?,
        request: HttpServletRequest,
    ): ModelAndView {
        val listing = missingPageService.findListing(listKey, selectionKey, language)
        val paging = Paging.of(request, listing.count())
        val head = buildHead(listing, paging)
        if (listing.isSets) {
            val sets =
                listing
                    .findSets()
                    .drop(paging.offset.toInt())
                    .take(paging.size)
            return ModelAndView("backoffice/missing-sets", "page", MissingSetsPage(head, sets))
        }
        val cards = missingPageService.findCards(listing, paging.toPageable())
        val page =
            MissingCardsPage(
                head = head,
                isRemovedList = listing.list == MissingList.REMOVED,
                cards = cards,
                lastPriced =
                    if (listing.list == MissingList.PRICES) missingPageService.findLastPriced(cards) else null,
            )
        return ModelAndView("backoffice/missing-cards", "page", page)
    }

    @GetMapping("/{kind}/csv")
    fun sendFile(
        @PathVariable("kind") listKey: String,
        @RequestParam("show") selectionKey: String?,
        @RequestParam language: String?,
        response: HttpServletResponse,
    ) {
        val listing = missingPageService.findListing(listKey, selectionKey, language)
        val name =
            listOfNotNull(
                "kortopia-missing",
                listing.list.key,
                listing.selection.key.takeIf { listing.lack != null },
                listing.language,
                Format.shortDayOf(clock.millis()),
            ).joinToString("-")
        Csv.send(response, name) { csv ->
            if (listing.isSets) {
                writeSets(csv, listing)
            } else {
                writeCards(csv, listing)
            }
        }
    }

    private fun buildHead(
        listing: Listing,
        paging: Paging,
    ): ListHead {
        val selections =
            listing.lack?.let {
                Selection.entries.map {
                    Choice(
                        title = it.title,
                        address = listing.buildAddress(shownSelection = it),
                        isHere = it == listing.selection,
                        count = listing.count(it),
                    )
                }
            }
        val allLanguages =
            Choice("All languages", listing.buildAddress(shownLanguage = null), listing.language == null)
        val eachLanguage =
            listing.languages.map {
                Choice(
                    title = Format.language(it),
                    address = listing.buildAddress(shownLanguage = it),
                    isHere = it == listing.language,
                    count = listing.countInLanguage(it),
                )
            }
        return ListHead(
            title = listing.list.title,
            explanation = listing.explanation,
            selections = selections,
            languages = listOf(allLanguages) + eachLanguage,
            nowhere =
                listing.nowhere.map {
                    Choice(
                        title = Format.language(it.language),
                        address = listing.buildAddress(shownLanguage = it.language),
                        isHere = false,
                        count = it.wholeSets,
                    )
                },
            file = listing.buildAddress(isFile = true),
            paging = paging,
        )
    }

    private fun writeSets(
        csv: Csv,
        listing: Listing,
    ) {
        csv.writeLine("Id", "Language", "Name", "Series", "Released", "Printed size", "Cards", "Last changed")
        for ((set, counts) in listing.findSets()) {
            csv.writeLine(
                set.id,
                Format.language(set.language),
                set.name,
                set.series,
                set.released,
                set.official,
                counts.cards,
                Format.shortDayOf(set.changed),
            )
        }
    }

    private fun writeCards(
        csv: Csv,
        listing: Listing,
    ) {
        val changed = if (listing.list == MissingList.REMOVED) "Removed" else "Last changed"
        csv.writeLine("Id", "Language", "Set id", "Set", "Number", "Name", "Linked to", changed)
        missingPageService.forEachCard(listing) {
            csv.writeLine(
                it.id,
                Format.language(it.language),
                it.set,
                it.setName,
                it.number,
                it.name,
                it.references
                    .map(CardReference::text)
                    .distinct()
                    .joinToString(" "),
                Format.shortDayOf(it.changed),
            )
        }
    }
}
