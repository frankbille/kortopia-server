package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.portfolio.copy.CardCondition
import dk.frankbille.kortopia.server.portfolio.copy.PastCopy

/** What a copy was from a day and until another. */
class CopyPeriod(
    val version: String,
    val condition: CardCondition?,
    val gradingCompany: String?,
    val gradingGrade: String?,
    val from: Long,
    val until: Long,
)

/**
 * The oldest first. What only was so within a day, isn't so at the end of any, and isn't here.
 *
 * @param past what the copy was before each change, the oldest first
 */
fun findPeriods(
    copy: HeldCopy,
    past: List<PastCopy>,
): List<CopyPeriod> {
    val goneDay = copy.removedAt?.let(::dayOf) ?: Long.MAX_VALUE
    var since = dayOf(copy.addedAt)
    val periods = ArrayList<CopyPeriod>(past.size + 1)
    for (was in past) {
        val until = dayOf(was.untilAt)
        periods +=
            CopyPeriod(
                was.version,
                was.condition,
                was.gradingCompany,
                was.gradingGrade,
                since,
                minOf(until, goneDay),
            )
        since = maxOf(since, until)
    }
    periods +=
        CopyPeriod(copy.version, copy.condition, copy.gradingCompany, copy.gradingGrade, since, goneDay)
    return periods.filter { it.from < it.until }
}
