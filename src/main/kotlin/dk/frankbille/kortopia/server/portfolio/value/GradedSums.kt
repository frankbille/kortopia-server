package dk.frankbille.kortopia.server.portfolio.value

import java.util.TreeMap

/** The copies that count with a graded price on each day, and what they are worth. */
class GradedSums(
    private val size: Int,
) {

    private val parts =
        TreeMap<PriceOrigin, GradedPartSums>(compareBy<PriceOrigin> { it.source }.thenBy { it.currency })

    /** How many of each card and version. Only those that have any. */
    val covered = HashMap<CardVersion, IntArray>()

    /** How many of all cards. */
    val copies = IntArray(size)

    fun findPart(origin: PriceOrigin): GradedPartSums = parts.getOrPut(origin) { GradedPartSums(size) }

    fun cover(
        cardVersion: CardVersion,
        place: Int,
        count: Int,
    ) {
        covered.getOrPut(cardVersion) { IntArray(size) }[place] += count
        copies[place] += count
    }

    /** @param isFirst the first day has nothing to be compared with */
    fun findParts(
        place: Int,
        isFirst: Boolean,
    ): List<GradedPart> =
        parts.mapNotNull { (origin, sum) ->
            val fromPrices = sum.fromPrices[place].takeUnless { isFirst }
            val fromCards = fromPrices?.let { sum.value[place] - sum.value[place - 1] - it }
            val isThere = sum.copies[place] > 0 || (fromPrices ?: 0) != 0L || (fromCards ?: 0) != 0L
            GradedPart(origin.source, origin.currency, sum.value[place], sum.copies[place], fromPrices, fromCards)
                .takeIf { isThere }
        }
}
