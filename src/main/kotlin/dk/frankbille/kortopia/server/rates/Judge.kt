package dk.frankbille.kortopia.server.rates

import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.util.TreeMap

/** @param new the days to save @param refused why the others weren't believed */
data class Judged(val new: List<RateDay>, val refused: List<String>)

/** The app can always count on these. */
private val NEEDED = listOf("DKK", "USD")

/** More than this in a day is far. Since 1999, the krone has moved 0.2% at the most and the dollar 5%; only currencies in trouble have moved more. */
private val FAR = BigDecimal("1.1")

/**
 * Which days of a [file] to believe.
 *
 * - The bank can correct a day until the next one is published, and never after. So the newest day we have may be replaced, and those before it are never touched.
 * - A day that misses a currency, or where a rate is far from the day before, waits until the day after says the same. It may be a mistake, but a currency
 *   can also go away, or really fall.
 * - If the file says something else than we know about a day that can't change, nothing in it is believed.
 *
 * @param saved the last two days we have, the oldest first, or fewer if there aren't any more
 */
fun judge(file: List<RateDay>, saved: List<RateDay>, today: LocalDate): Judged {
    val days = file.filter { it.day <= today }
    val refused = ArrayList<String>()
    if (days.size < file.size) refused += "It has days that haven't been yet"

    val kept = TreeMap(saved.associateBy { it.day })
    val newest = saved.lastOrNull()?.day
    for (known in saved.dropLast(1)) {
        val again = days.find { it.day == known.day } ?: continue
        objection(known, again)?.let { throw StrangeRates("it isn't what we know about ${known.day}: $it") }
    }

    val new = ArrayList<RateDay>()
    for ((index, day) in days.withIndex()) {
        if (newest != null && day.day < newest) continue
        val before = (kept.lowerEntry(day.day) ?: kept.floorEntry(day.day))?.value
        val after = days.getOrNull(index + 1)
        val missing = NEEDED.filterNot { it in day.rates }
        // The very first day has none before it, and is compared with the one after instead.
        val objection = if (missing.isNotEmpty()) "${missing.joinToString()} is missing" else (before ?: after)?.let { objection(it, day) }
        val confirmed = missing.isEmpty() && before != null && after != null && objection(day, after) == null &&
            (before.rates.keys - day.rates.keys).none { it in after.rates }
        if (objection != null && !confirmed) {
            refused += "${day.day}: $objection"
        } else if (kept.put(day.day, day) != day) {
            new += day
        }
    }
    return Judged(new, refused)
}

/** Why [day] is strange after [before], or null if it isn't. */
private fun objection(before: RateDay, day: RateDay): String? {
    val missing = before.rates.keys - day.rates.keys
    if (missing.isNotEmpty()) return "${missing.joinToString()} is missing"
    return before.rates.entries.firstOrNull { (currency, rate) -> isFar(rate, day.rates.getValue(currency)) }
        ?.let { (currency, rate) -> "$currency went from ${rate.toPlainString()} to ${day.rates.getValue(currency).toPlainString()}" }
}

private fun isFar(a: BigDecimal, b: BigDecimal): Boolean = maxOf(a, b).divide(minOf(a, b), MathContext.DECIMAL64) > FAR
