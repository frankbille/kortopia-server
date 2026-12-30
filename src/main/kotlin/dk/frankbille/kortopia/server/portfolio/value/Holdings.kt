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
        val goneDay = copy.removedAt?.let(::dayOf) ?: Long.MAX_VALUE
        var since = dayOf(copy.addedAt)
        for (was in past) {
            val until = dayOf(was.untilAt)
            add(
                CardVersion(copy.cardId, was.version),
                findShare(was.condition, was.gradingCompany),
                since,
                minOf(until, goneDay),
            )
            since = maxOf(since, until)
        }
        val share = findShare(copy.condition, copy.gradingCompany)
        add(CardVersion(copy.cardId, copy.version), share, since, goneDay)
    }

    fun findByCardVersion(): Map<CardVersion, List<Holding>> = holdings.mapValues { it.value.values.toList() }

    /** From a day and until another. What only was so within a day, isn't so at the end of any. */
    private fun add(
        cardVersion: CardVersion,
        share: Int,
        from: Long,
        until: Long,
    ) {
        if (from >= until) {
            return
        }
        val holding =
            holdings
                .getOrPut(cardVersion) { HashMap() }
                .getOrPut(share) { Holding(share) }
        holding.add(1, from)
        if (until != Long.MAX_VALUE) {
            holding.add(-1, until)
        }
    }
}
