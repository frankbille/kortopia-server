package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.portfolio.copy.PastCopy

/** The holdings of one user, by card and version. */
class Holdings {

    private val holdings = HashMap<CardVersion, HashMap<Int, Holding>>()

    /** @param past what the copy was before each change, the oldest first */
    fun addCopy(
        copy: HeldCopy,
        past: List<PastCopy>,
    ) {
        for (period in findPeriods(copy, past)) {
            val share = findShare(period.condition, period.gradingCompany)
            holdings
                .getOrPut(CardVersion(copy.cardId, period.version)) { HashMap() }
                .getOrPut(share) { Holding(share) }
                .add(period)
        }
    }

    fun findByCardVersion(): Map<CardVersion, List<Holding>> = holdings.mapValues { it.value.values.toList() }
}
