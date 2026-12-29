package dk.frankbille.kortopia.server.portfolio.value

import dk.frankbille.kortopia.server.portfolio.copy.CardCondition
import dk.frankbille.kortopia.server.portfolio.copy.PastCopy

/** The holdings of one user, by card and version. */
class Holdings {

    private val holdings = HashMap<CardVersion, HashMap<String, Holding>>()

    /** @param past what the copy was before each change, the oldest first */
    fun addCopy(
        copy: HeldCopy,
        past: List<PastCopy>,
    ) {
        val goneDay = copy.removedAt?.let(::dayOf) ?: Long.MAX_VALUE
        var since = dayOf(copy.addedAt)
        for (was in past) {
            val until = dayOf(was.untilAt)
            add(CardVersion(copy.cardId, was.version), was.condition, since, minOf(until, goneDay))
            since = maxOf(since, until)
        }
        add(CardVersion(copy.cardId, copy.version), copy.condition, since, goneDay)
    }

    fun findByCardVersion(): Map<CardVersion, List<Holding>> = holdings.mapValues { it.value.values.toList() }

    /** From a day and until another. What only was so within a day, isn't so at the end of any. */
    private fun add(
        cardVersion: CardVersion,
        condition: CardCondition?,
        from: Long,
        until: Long,
    ) {
        if (from >= until) {
            return
        }
        val grade = findGrade(condition)
        val holding =
            holdings
                .getOrPut(cardVersion) { HashMap() }
                .getOrPut(grade) { Holding(grade) }
        holding.add(1, from)
        if (until != Long.MAX_VALUE) {
            holding.add(-1, until)
        }
    }
}
