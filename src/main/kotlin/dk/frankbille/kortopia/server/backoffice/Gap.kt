package dk.frankbille.kortopia.server.backoffice

/**
 * How much is missing in one language, divided into what stands out and what is known.
 *
 * What is missing in a whole set, or a whole language, was never there to get. Then it says so once, instead of a line
 * for each card, which would hide the one card that is missing in a set where all others are there. Nothing here knows
 * any language or source: it follows from what the server has at the moment, so a language that gets its first prices
 * moves by itself.
 */
data class Gap(
    val language: String,
    val standsOut: Long,
    val wholeSets: Long,
    val inWholeSets: Long,
    val all: Long,
    val isNowhere: Boolean,
) {

    companion object {

        fun of(
            language: String,
            lack: Lack,
            sets: List<SetCounts>,
        ): Gap {
            val counts =
                sets
                    .map { it.counts }
                    .filter { it.cards > 0 }
            val whole = counts.filter { lack.countHaving(it) == 0L }
            val all = counts.sumOf(lack::countLacking)
            val inWhole = whole.sumOf { lack.countLacking(it) - lack.countLost(it) }
            return Gap(
                language = language,
                standsOut = all - inWhole,
                wholeSets = whole.size.toLong(),
                inWholeSets = inWhole,
                all = all,
                isNowhere = whole.size == counts.size && whole.all { lack.countLost(it) == 0L },
            )
        }
    }
}
