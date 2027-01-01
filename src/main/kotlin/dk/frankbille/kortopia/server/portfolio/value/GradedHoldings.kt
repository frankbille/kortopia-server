package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.portfolio.copy.PastCopy

/**
 * The graded copies of one user, beside [Holdings]. There they are together with all others that have the whole price,
 * and must stay so: `fromPrices` would be another for apps that are out.
 */
class GradedHoldings {

    private val holdings = HashMap<GradedKey, Holding>()

    /** @param past what the copy was before each change, the oldest first */
    fun addCopy(
        copy: HeldCopy,
        past: List<PastCopy>,
    ) {
        for (period in findPeriods(copy, past)) {
            val company = period.gradingCompany ?: continue
            val grade = period.gradingGrade ?: continue
            holdings
                .getOrPut(GradedKey(copy.cardId, period.version, company, grade)) {
                    Holding(findShare(period.condition, company))
                }.add(period)
        }
    }

    fun findByKey(): Map<GradedKey, Holding> = holdings
}
