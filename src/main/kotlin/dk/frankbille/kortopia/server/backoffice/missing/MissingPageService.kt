package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.CardRow
import dk.frankbille.kortopia.server.backoffice.CardRowService
import dk.frankbille.kortopia.server.backoffice.CatalogStatisticsService
import dk.frankbille.kortopia.server.backoffice.Format
import dk.frankbille.kortopia.server.backoffice.Gap
import dk.frankbille.kortopia.server.backoffice.Lack
import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import org.springframework.data.domain.Limit
import org.springframework.data.domain.Pageable
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

private const val CARDS_READ_AT_ONCE = 2000

/** What the pages about what is missing show. It only reads, without a transaction. */
@Service
class MissingPageService(
    private val missingPageRepository: MissingPageRepository,
    private val catalogStatisticsService: CatalogStatisticsService,
    private val cardRowService: CardRowService,
) {

    /** A line for each language. */
    fun findRows(): List<MissingRow> {
        val sets = catalogStatisticsService.findSets()
        val removed = countRemoved()
        val setsByLanguage = sets.groupBy { it.set.language }
        return (setsByLanguage.keys + removed.keys)
            .sortedBy(Format::language)
            .map { language ->
                val ofLanguage = setsByLanguage[language].orEmpty()
                MissingRow(
                    language = language,
                    pictures = Gap.of(language, Lack.PICTURES, ofLanguage),
                    prices = Gap.of(language, Lack.PRICES, ofLanguage),
                    emptySets = ofLanguage.count { it.counts.cards == 0L }.toLong(),
                    removed = removed[language] ?: 0,
                )
            }
    }

    /**
     * @param listKey which list, as in the address
     * @param selectionKey which part of it, as in the address
     */
    fun findListing(
        listKey: String,
        selectionKey: String?,
        language: String?,
    ): Listing {
        val list = MissingList.entries.firstOrNull { it.key == listKey } ?: throw MissingListNotFoundException()
        val selection =
            if (list.lack == null) {
                Selection.ALL
            } else {
                Selection.entries.firstOrNull { it.key == selectionKey } ?: Selection.STANDS_OUT
            }
        val sets = catalogStatisticsService.findSets()
        val removed = if (list == MissingList.REMOVED) countRemoved() else emptyMap()
        return Listing(list, selection, sets, removed, language)
    }

    fun findCards(
        listing: Listing,
        pageable: Pageable,
    ): List<CardRow> {
        val isAnySet = listing.selection == Selection.ALL
        val setIds = if (isAnySet) emptyList() else listing.idsOfPartlyLackingSets
        val isAnyLanguage = listing.language == null
        val language = listing.language.orEmpty()
        val cardIds =
            when (listing.list) {
                MissingList.REMOVED -> {
                    missingPageRepository.findRemovedIds(isAnyLanguage, language, pageable)
                }

                MissingList.PICTURES -> {
                    missingPageRepository.findIdsWithoutPicture(isAnySet, setIds, isAnyLanguage, language, pageable)
                }

                MissingList.PRICES -> {
                    missingPageRepository.findIdsWithoutPrice(isAnySet, setIds, isAnyLanguage, language, pageable)
                }

                MissingList.EMPTY_SETS -> {
                    error("Those are sets")
                }
            }
        return cardRowService.findRows(cardIds)
    }

    /** The same cards in the order of their ids, some at a time, so that a long list is never in memory. */
    fun forEachCard(
        listing: Listing,
        work: (CardRow) -> Unit,
    ) {
        var afterId = ""
        do {
            val cardIds = findCardIdsAfter(listing, afterId)
            cardRowService.findRows(cardIds).forEach(work)
            afterId = cardIds.lastOrNull() ?: break
        } while (cardIds.size == CARDS_READ_AT_ONCE)
    }

    /** The last day each of these cards had a price, for those that ever had one. */
    fun findLastPriced(cards: List<CardRow>): Map<String, Long> =
        missingPageRepository
            .findLastPriced(cards.map { it.id })
            .filter { it.day != null }
            .groupBy { it.cardId }
            .mapValues { (_, series) -> series.maxOf { it.day!! }.toLong() }

    private fun findCardIdsAfter(
        listing: Listing,
        afterId: String,
    ): List<String> {
        val isAnySet = listing.selection == Selection.ALL
        val setIds = if (isAnySet) emptyList() else listing.idsOfPartlyLackingSets
        val isAnyLanguage = listing.language == null
        val language = listing.language.orEmpty()
        val limit = Limit.of(CARDS_READ_AT_ONCE)
        return when (listing.list) {
            MissingList.REMOVED -> {
                missingPageRepository.findRemovedIdsAfter(isAnyLanguage, language, afterId, limit)
            }

            MissingList.PICTURES -> {
                missingPageRepository
                    .findIdsWithoutPictureAfter(isAnySet, setIds, isAnyLanguage, language, afterId, limit)
            }

            MissingList.PRICES -> {
                missingPageRepository
                    .findIdsWithoutPriceAfter(isAnySet, setIds, isAnyLanguage, language, afterId, limit)
            }

            MissingList.EMPTY_SETS -> {
                error("Those are sets")
            }
        }
    }

    private fun countRemoved(): Map<String, Long> =
        missingPageRepository
            .countRemoved()
            .associate { it.language to it.cards }
}

class MissingListNotFoundException :
    ErrorCodeException("There is no such list", ErrorCode.NOT_FOUND, HttpStatus.NOT_FOUND)
