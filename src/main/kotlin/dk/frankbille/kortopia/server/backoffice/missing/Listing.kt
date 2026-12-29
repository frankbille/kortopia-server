package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.Gap
import dk.frankbille.kortopia.server.backoffice.Lack
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.backoffice.QueryParameter
import dk.frankbille.kortopia.server.backoffice.SetCounts

/**
 * What was asked for: a list, and which part of it. The page and the file show the same.
 *
 * @param allSets all sets that aren't removed
 * @param removed how many cards are removed in each language, only for the list of them
 * @param askedLanguage whatever was asked for. A language that isn't in the list is all of them
 */
class Listing(
    val list: MissingList,
    val selection: Selection,
    private val allSets: List<SetCounts>,
    private val removed: Map<String, Long>,
    askedLanguage: String?,
) {

    val lack = list.lack

    val languages: List<String> =
        (allSets.map { it.set.language } + removed.keys)
            .distinct()
            .sortedBy(Format::language)

    val language: String? = askedLanguage?.takeIf { it in languages }

    private val gaps: List<Gap> =
        lack
            ?.let { lack ->
                languages.map { language -> Gap.of(language, lack, allSets.filter { it.set.language == language }) }
            }.orEmpty()

    val isSets = list == MissingList.EMPTY_SETS || selection == Selection.WHOLE_SETS

    /** The languages where no card has it. They are only shown when one asks for that language. */
    val nowhere: List<Gap> =
        if (selection == Selection.WHOLE_SETS) {
            gaps.filter { it.isNowhere && it.wholeSets > 0 && it.language != language }
        } else {
            emptyList()
        }

    /** The sets where some cards have it and others don't. */
    val idsOfPartlyLackingSets: List<String>
        get() {
            val lack = lack ?: return emptyList()
            return allSets
                .filter { lack.countHaving(it.counts) > 0 && lack.countLacking(it.counts) > 0 }
                .map { it.set.id }
        }

    val explanation: String =
        when {
            list == MissingList.EMPTY_SETS -> {
                "Sets that no card is in."
            }

            list == MissingList.REMOVED -> {
                "Cards that were here and have been removed. They come back when they are delivered again."
            }

            selection == Selection.WHOLE_SETS -> {
                "Sets where no card has a ${lack!!.what}."
            }

            selection == Selection.ALL -> {
                "Every card without a ${lack!!.what}."
            }

            lack == Lack.PICTURES -> {
                "Cards without a picture, in sets where other cards have one."
            }

            else -> {
                "Cards that had a price and no longer have one, and then cards that never had one, " +
                    "in sets where other cards do."
            }
        }

    /** How many lines there are in what was asked for, or in another part of the list. */
    fun count(shownSelection: Selection = selection): Long {
        val asked = language
        if (asked != null) {
            return countInLanguage(asked, shownSelection)
        }
        val leftOut =
            gaps
                .filter { it.isNowhere && shownSelection == Selection.WHOLE_SETS }
                .map { it.language }
        return languages
            .filter { it !in leftOut }
            .sumOf { countInLanguage(it, shownSelection) }
    }

    fun countInLanguage(
        ofLanguage: String,
        shownSelection: Selection = selection,
    ): Long {
        val gap = gaps.firstOrNull { it.language == ofLanguage }
        return when {
            list == MissingList.REMOVED -> {
                removed[ofLanguage] ?: 0
            }

            gap == null -> {
                allSets
                    .count { it.set.language == ofLanguage && it.counts.cards == 0L }
                    .toLong()
            }

            shownSelection == Selection.STANDS_OUT -> {
                gap.standsOut
            }

            shownSelection == Selection.WHOLE_SETS -> {
                gap.wholeSets
            }

            else -> {
                gap.all
            }
        }
    }

    /** Newest first, so a set that has just come is on top. Only for a list of sets. */
    fun findSets(): List<SetCounts> {
        val leftOut = nowhere.map { it.language }
        return allSets
            .filter { language == null || it.set.language == language }
            .filter {
                if (lack == null) {
                    it.counts.cards == 0L
                } else {
                    it.counts.cards > 0 &&
                        lack.countHaving(it.counts) == 0L &&
                        (language != null || it.set.language !in leftOut)
                }
            }.sortedWith(compareByDescending<SetCounts> { it.set.released.orEmpty() }.thenBy { it.set.id })
    }

    fun buildAddress(
        shownSelection: Selection = selection,
        shownLanguage: String? = language,
        isFile: Boolean = false,
    ): String {
        val file = if (isFile) "/csv" else ""
        return PageAddresses.page(
            "${PageAddresses.MISSING}/${list.key}$file",
            QueryParameter("show", shownSelection.key.takeIf { lack != null }),
            QueryParameter("language", shownLanguage),
        )
    }
}
