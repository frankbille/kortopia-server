package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.portfolio.ZONE
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** How numbers, sizes and times are written on the pages, where it is `format`. Times are in the zone that a day of prices is in. */
object Format {
    private val dayText = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
    private val someDayText = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val monthText = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
    private val timeText = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.ENGLISH).withZone(ZONE)

    fun number(number: Long): String = String.format(Locale.ENGLISH, "%,d", number)

    fun count(number: Long, one: String): String = count(number, one, "${one}s")

    fun count(number: Long, one: String, many: String): String = "${number(number)} ${if (number == 1L) one else many}"

    /** For a number that is only known roughly. */
    fun about(number: Long): String = when {
        number >= 999_500 -> String.format(Locale.ENGLISH, "about %,.1f million", number / 1e6)
        number >= 1000 -> "about ${number((number + 500) / 1000 * 1000)}"
        else -> "about ${number(number)}"
    }

    /** With 1,000 bytes to a kilobyte, as disks are sold. */
    fun size(bytes: Long): String {
        if (bytes < 1000) return count(bytes, "byte")
        var size = bytes / 1000.0
        var unit = 0
        // 999.95 would be written as 1,000.0 of the smaller unit.
        while (size >= 999.95 && unit < 3) {
            size /= 1000
            unit++
        }
        return String.format(Locale.ENGLISH, "%,.1f %s", size, listOf("KB", "MB", "GB", "TB")[unit])
    }

    /** Whole percent, rounded down: 100% is only said when nothing is missing. */
    fun share(part: Long, whole: Long): String = when {
        whole <= 0 -> ""
        part <= 0 -> "0%"
        part * 100 < whole -> "under 1%"
        else -> "${minOf(part, whole) * 100 / whole}%"
    }

    /** An amount in hundredths. */
    fun amount(hundredths: Long, currency: String): String = String.format(Locale.ENGLISH, "%,d.%02d %s", hundredths / 100, hundredths % 100, currency)

    /** `about 1,200 EUR`: the first two digits, for what shouldn't be known exactly. */
    fun roughly(hundredths: Long, currency: String): String {
        val whole = (hundredths + 50) / 100
        if (whole < 10) return "under 10 $currency"
        var step = 1L
        while (whole / step >= 100) step *= 10
        return "about ${number((whole + step / 2) / step * step)} $currency"
    }

    /** How long something took: `850 ms`, `1.7 seconds`, `12 minutes`. */
    fun took(millis: Long): String = when {
        millis < 1000 -> "$millis ms"
        millis < 59_950 -> String.format(Locale.ENGLISH, "%.1f seconds", millis / 1000.0)
        millis < 3_570_000 -> count((millis + 30_000) / 60_000, "minute")
        else -> ((millis + 30_000) / 60_000).let { "${count(it / 60, "hour")} ${count(it % 60, "minute")}" }
    }

    /** With a sign, for a change. */
    fun change(hundredths: Long, currency: String): String = (if (hundredths > 0) "+" else if (hundredths < 0) "−" else "") + amount(abs(hundredths), currency)

    fun percent(before: Long, now: Long): String = when {
        before == 0L -> if (now == 0L) "0.0%" else "from nothing"
        else -> (100.0 * (now - before) / before).let { (if (abs(it) < 0.05) "" else if (it > 0) "+" else "−") + String.format(Locale.ENGLISH, if (abs(it) < 100) "%.1f%%" else "%,.0f%%", abs(it)) }
    }

    /** Amounts beside a chart, where the currency is said once. */
    fun scale(hundredths: List<Long>): List<String> =
        if (hundredths.all { it % 100 == 0L }) hundredths.map { number(it / 100) } else hundredths.map { String.format(Locale.ENGLISH, "%,d.%02d", it / 100, it % 100) }

    /** `44.0k`, where there is little room. */
    fun brief(number: Long): String = when {
        number < 1000 -> number.toString()
        number < 99_950 -> String.format(Locale.ENGLISH, "%.1fk", number / 1000.0)
        else -> "${(number + 500) / 1000}k"
    }

    /** `ja` is Japanese. A language that Java doesn't know is shown as it is. */
    fun language(tag: String): String = Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH).ifEmpty { tag }

    /** A day as the number of days since 1970. */
    fun day(day: Long): String = day(LocalDate.ofEpochDay(day))

    fun day(day: LocalDate): String = dayText.format(day)

    /** `14 Jun 2030` */
    fun someDay(day: Long): String = someDayText.format(LocalDate.ofEpochDay(day))

    fun month(month: YearMonth): String = monthText.format(month)

    /** `9–12 June 2030` */
    fun days(first: Long, last: Long): String {
        val (from, to) = LocalDate.ofEpochDay(first) to LocalDate.ofEpochDay(last)
        return if (from == to) day(to) else if (YearMonth.from(from) == YearMonth.from(to)) "${from.dayOfMonth}–${day(to)}" else "${day(from)} – ${day(to)}"
    }

    /** Days that follow each other are written as one. */
    fun ranges(days: List<Long>): List<String> {
        val ranges = ArrayList<Pair<Long, Long>>()
        for (day in days.sorted()) if (ranges.lastOrNull()?.second == day - 1) ranges[ranges.size - 1] = ranges.last().first to day else ranges += day to day
        return ranges.map { (first, last) -> days(first, last) }
    }

    fun dayOf(millis: Long): String = day(LocalDate.ofInstant(Instant.ofEpochMilli(millis), ZONE))

    /** `2030-06-14`, for tables and files. */
    fun shortDay(day: Long): String = LocalDate.ofEpochDay(day).toString()

    fun shortDayOf(millis: Long): String = LocalDate.ofInstant(Instant.ofEpochMilli(millis), ZONE).toString()

    fun time(millis: Long): String = timeText.format(Instant.ofEpochMilli(millis))

    fun ago(millis: Long, now: Long): String {
        val since = Duration.ofMillis(now - millis)
        return when {
            since.toMinutes() < 1 -> "just now"
            since.toHours() < 1 -> "${count(since.toMinutes(), "minute")} ago"
            since.toDays() < 1 -> "${count(since.toHours(), "hour")} ago"
            else -> "${count(since.toDays(), "day")} ago"
        }
    }
}
