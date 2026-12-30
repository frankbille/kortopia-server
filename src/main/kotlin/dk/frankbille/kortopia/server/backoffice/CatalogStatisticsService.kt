package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.card.CardSet
import dk.frankbille.kortopia.server.card.CardSetRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper

/** The sets, with what there is of their cards. It only reads, without a transaction. */
@Service
class CatalogStatisticsService(
    private val cardSetRepository: CardSetRepository,
    private val catalogStatisticsRepository: CatalogStatisticsRepository,
    private val objectMapper: ObjectMapper,
) {

    /** All sets that aren't removed, or those of one language. */
    fun findSets(language: String? = null): List<SetCounts> {
        val sets =
            cardSetRepository
                .findPresent(language == null, listOfNotNull(language))
                .map(::describeSet)
        val printedSizes = sets.associate { it.id to (it.official ?: 0) }
        val counted =
            if (language == null) {
                catalogStatisticsRepository.countAllSets(printedSizes)
            } else {
                catalogStatisticsRepository.countSetsOfLanguage(language, printedSizes)
            }
        val countedBySet = counted.associateBy { it.setId }
        return sets.map { buildSetCounts(it, countedBySet[it.id]) }
    }

    /** Also one that is removed. */
    fun findSet(setId: String): SetCounts? {
        val set = findSetInfo(setId) ?: return null
        val counted = catalogStatisticsRepository.countSet(set.id, set.official ?: 0)
        return buildSetCounts(set, counted.firstOrNull())
    }

    /** Also one that is removed. Without counting its cards. */
    fun findSetInfo(setId: String): SetInfo? =
        cardSetRepository
            .findByIdOrNull(setId)
            ?.let(::describeSet)

    private fun buildSetCounts(
        set: SetInfo,
        counted: SetCardCounts?,
    ): SetCounts {
        if (counted == null) {
            return SetCounts(set, CardCounts(sets = 1, printed = set.official ?: 0))
        }
        val isComparable = counted.plainNumbers > 0
        val counts =
            CardCounts(
                sets = 1,
                cards = counted.cards,
                pictures = counted.pictures,
                prices = counted.prices,
                lost = counted.lost,
                printed = if (isComparable) set.official ?: 0 else 0,
                found = if (isComparable) counted.found else 0,
                fingerprints = counted.fingerprints,
            )
        return SetCounts(set, counts)
    }

    private fun describeSet(cardSet: CardSet): SetInfo {
        val body = objectMapper.readTree(cardSet.body)
        return SetInfo(
            id = cardSet.id,
            language = cardSet.language,
            name = body.findText("name").orEmpty(),
            names = body.findOtherNames(),
            series = body.findText("series"),
            code = body.findText("code"),
            released = body.findText("releaseDate"),
            // 0 is how some say that nothing is printed.
            official =
                body
                    .get("official")
                    ?.asLong()
                    ?.takeIf { it > 0 },
            changed = cardSet.updatedAt,
            isRemoved = cardSet.isRemoved,
        )
    }
}
