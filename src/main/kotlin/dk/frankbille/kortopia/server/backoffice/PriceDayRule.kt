package dk.frankbille.kortopia.server.backoffice

/** A day is compared with this many days before it that had prices. */
private const val USUAL_DAYS = 14

/** In percent of the usual number. */
private const val FEW = 80

private const val HUNDRED_PERCENT = 100

/** Whether a day came only in part. */
object PriceDayRule {

    /**
     * Each language is looked at by itself, as one that is missing altogether can be a small part of all prices. What is
     * usual is the middle one of the days before, so one strange day changes nothing, and a change that lasts is the
     * usual after a week. More than usual is never strange: that is how a new language begins.
     */
    fun judge(
        rows: Map<Long, Map<String, DayTotals>>,
        language: String?,
        until: Long,
    ): List<PriceDay> {
        val last = maxOf(rows.keys.maxOrNull() ?: return emptyList(), until)
        val languages =
            if (language == null) {
                rows
                    .values
                    .flatMap { it.keys }
                    .distinct()
                    .sortedBy(Format::language)
            } else {
                listOf(language)
            }
        val before = ArrayDeque<Map<String, DayTotals>>()
        val first =
            rows
                .filterValues { row -> languages.any { it in row } }
                .keys
                .minOrNull()
                ?: return emptyList()
        return (rows.keys.min()..last)
            .map { day ->
                val row = rows[day].orEmpty()
                val here = row.filterKeys { it in languages }
                val tooFew = findTooFew(languages, before, here)
                if (row.isNotEmpty()) {
                    before.addLast(row)
                    if (before.size > USUAL_DAYS) {
                        before.removeFirst()
                    }
                }
                PriceDay(day, here.values.fold(DayTotals(), DayTotals::plus), here, tooFew)
            }.dropWhile { it.day < first }
    }

    private fun findTooFew(
        languages: List<String>,
        before: List<Map<String, DayTotals>>,
        here: Map<String, DayTotals>,
    ): List<TooFew> {
        if (before.isEmpty()) {
            return emptyList()
        }
        return languages.mapNotNull { language ->
            val usually = before.map { it[language]?.prices ?: 0 }.sorted()[before.size / 2]
            val prices = here[language]?.prices ?: 0
            if (prices * HUNDRED_PERCENT < usually * FEW) TooFew(language, prices, usually) else null
        }
    }
}
