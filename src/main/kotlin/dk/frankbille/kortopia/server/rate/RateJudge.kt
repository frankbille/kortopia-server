package dk.frankbille.kortopia.server.rate

import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.util.TreeMap

/** The app can always count on these. */
private val NEEDED = listOf("DKK", "USD")

/**
 * More than this in a day is far. Since 1999, the krone has moved 0.2% at the most and the dollar 5%; only currencies
 * in trouble have moved more.
 */
private val FAR = BigDecimal("1.1")

/**
 * Which days of a file to believe.
 *
 * - The bank can correct a day until the next one is published, and never after. So the newest day we have may be
 *   replaced, and those before it are never touched.
 * - A day that misses a currency, or where a rate is far from the day before, waits until the day after says the same.
 *   It may be a mistake, but a currency can also go away, or really fall.
 * - If the file says something else than we know about a day that can't change, nothing in it is believed.
 */
object RateJudge {

    /** @param saved the last two days we have, the oldest first, or fewer if there aren't any more */
    fun judge(
        file: List<DailyRates>,
        saved: List<DailyRates>,
        today: LocalDate,
    ): Judgement {
        val days = file.filter { it.day <= today }
        val refusals = ArrayList<String>()
        if (days.size < file.size) {
            refusals += "It has days that haven't been yet"
        }

        requireTheSameOlderDays(days, saved)

        val kept = TreeMap(saved.associateBy { it.day })
        val newest = saved.lastOrNull()?.day
        val newDays = ArrayList<DailyRates>()
        for ((index, day) in days.withIndex()) {
            if (newest != null && day.day < newest) continue
            val before = (kept.lowerEntry(day.day) ?: kept.floorEntry(day.day))?.value
            val after = days.getOrNull(index + 1)
            val missing = NEEDED.filterNot { it in day.rates }
            // The very first day has none before it, and is compared with the one after instead.
            val objection =
                if (missing.isNotEmpty()) {
                    "${missing.joinToString()} is missing"
                } else {
                    (before ?: after)?.let { findObjection(it, day) }
                }
            if (objection != null && !isConfirmed(before, day, after)) {
                refusals += "${day.day}: $objection"
            } else if (kept.put(day.day, day) != day) {
                newDays += day
            }
        }
        return Judgement(newDays, refusals)
    }

    /** Throws if the file says something else about a saved day that the bank can't change any more. */
    private fun requireTheSameOlderDays(
        days: List<DailyRates>,
        saved: List<DailyRates>,
    ) {
        for (known in saved.dropLast(1)) {
            val again = days.find { it.day == known.day } ?: continue
            findObjection(known, again)?.let {
                throw StrangeRatesException("it isn't what we know about ${known.day}: $it")
            }
        }
    }

    /** Does the day [after] say the same as a [day] that is strange? */
    private fun isConfirmed(
        before: DailyRates?,
        day: DailyRates,
        after: DailyRates?,
    ): Boolean =
        NEEDED.all { it in day.rates } &&
            before != null &&
            after != null &&
            findObjection(day, after) == null &&
            (before.rates.keys - day.rates.keys).none { it in after.rates }

    /** Why [day] is strange after [before], or null if it isn't. */
    private fun findObjection(
        before: DailyRates,
        day: DailyRates,
    ): String? {
        val missing = before.rates.keys - day.rates.keys
        if (missing.isNotEmpty()) return "${missing.joinToString()} is missing"
        return before.rates.entries
            .firstOrNull { (currency, rate) -> isFar(rate, day.rates.getValue(currency)) }
            ?.let { (currency, rate) ->
                "$currency went from ${rate.toPlainString()} to ${day.rates.getValue(currency).toPlainString()}"
            }
    }

    private fun isFar(
        rate: BigDecimal,
        otherRate: BigDecimal,
    ): Boolean = maxOf(rate, otherRate).divide(minOf(rate, otherRate), MathContext.DECIMAL64) > FAR
}
