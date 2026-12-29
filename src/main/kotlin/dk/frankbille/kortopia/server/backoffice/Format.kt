package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.portfolio.value.ZONE
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val DAY_PATTERN = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
private val SHORT_MONTH_PATTERN = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val MONTH_PATTERN = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val TIME_PATTERN = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.ENGLISH).withZone(ZONE)

/** From here, a rounded number is a million or more. */
private const val SAID_IN_MILLIONS = 999_500

private const val BYTES_IN_KILOBYTE = 1000
private val SIZE_UNITS = listOf("KB", "MB", "GB", "TB")

/** 999.95 would be written as 1,000.0 of the smaller unit. */
private const val NEXT_UNIT = 999.95

/** From here, the seconds would be written as 60.0. */
private const val SAID_IN_MINUTES = 59_950

/** From here, the minutes would be rounded to 60. */
private const val SAID_IN_HOURS = 3_570_000

private const val MILLIS_IN_MINUTE = 60_000
private const val HALF_MINUTE = 30_000

/** From here, the thousands would be written as 100.0k. */
private const val WITHOUT_DECIMAL = 99_950

/**
 * How numbers, sizes and times are written on the pages, where it is `format`. Times are in the zone that a day of
 * prices is in.
 */
object Format {

    fun number(number: Long): String = String.format(Locale.ENGLISH, "%,d", number)

    fun count(
        number: Long,
        singular: String,
    ): String = count(number, singular, "${singular}s")

    fun count(
        number: Long,
        singular: String,
        plural: String,
    ): String = "${number(number)} ${if (number == 1L) singular else plural}"

    /** For a number that is only known roughly. */
    fun about(number: Long): String =
        when {
            number >= SAID_IN_MILLIONS -> String.format(Locale.ENGLISH, "about %,.1f million", number / 1e6)
            number >= 1000 -> "about ${number((number + 500) / 1000 * 1000)}"
            else -> "about ${number(number)}"
        }

    /** With 1,000 bytes to a kilobyte, as disks are sold. */
    fun size(bytes: Long): String {
        if (bytes < BYTES_IN_KILOBYTE) {
            return count(bytes, "byte")
        }
        var size = bytes / BYTES_IN_KILOBYTE.toDouble()
        var unit = 0
        while (size >= NEXT_UNIT && unit < SIZE_UNITS.lastIndex) {
            size /= BYTES_IN_KILOBYTE
            unit++
        }
        return String.format(Locale.ENGLISH, "%,.1f %s", size, SIZE_UNITS[unit])
    }

    /** Whole percent, rounded down: 100% is only said when nothing is missing. */
    fun share(
        part: Long,
        whole: Long,
    ): String =
        when {
            whole <= 0 -> ""
            part <= 0 -> "0%"
            part * 100 < whole -> "under 1%"
            else -> "${minOf(part, whole) * 100 / whole}%"
        }

    /** An amount in hundredths. */
    fun amount(
        hundredths: Long,
        currency: String,
    ): String = String.format(Locale.ENGLISH, "%,d.%02d %s", hundredths / 100, hundredths % 100, currency)

    /** `about 1,200 EUR`: the first two digits, for what shouldn't be known exactly. */
    fun roughly(
        hundredths: Long,
        currency: String,
    ): String {
        val whole = (hundredths + 50) / 100
        if (whole < 10) {
            return "under 10 $currency"
        }
        var step = 1L
        while (whole / step >= 100) {
            step *= 10
        }
        return "about ${number((whole + step / 2) / step * step)} $currency"
    }

    /** How long something took: `850 ms`, `1.7 seconds`, `12 minutes`. */
    fun took(millis: Long): String =
        when {
            millis < 1000 -> {
                "$millis ms"
            }

            millis < SAID_IN_MINUTES -> {
                String.format(Locale.ENGLISH, "%.1f seconds", millis / 1000.0)
            }

            millis < SAID_IN_HOURS -> {
                count((millis + HALF_MINUTE) / MILLIS_IN_MINUTE, "minute")
            }

            else -> {
                val minutes = (millis + HALF_MINUTE) / MILLIS_IN_MINUTE
                "${count(minutes / 60, "hour")} ${count(minutes % 60, "minute")}"
            }
        }

    /** With a sign, for a change. */
    fun change(
        hundredths: Long,
        currency: String,
    ): String {
        val sign =
            when {
                hundredths > 0 -> "+"
                hundredths < 0 -> "−"
                else -> ""
            }
        return sign + amount(abs(hundredths), currency)
    }

    fun percent(
        before: Long,
        now: Long,
    ): String {
        if (before == 0L) {
            return if (now == 0L) "0.0%" else "from nothing"
        }
        val percent = 100.0 * (now - before) / before
        val sign =
            when {
                abs(percent) < 0.05 -> ""
                percent > 0 -> "+"
                else -> "−"
            }
        val pattern = if (abs(percent) < 100) "%.1f%%" else "%,.0f%%"
        return sign + String.format(Locale.ENGLISH, pattern, abs(percent))
    }

    /** Amounts beside a chart, where the currency is said once. */
    fun scale(hundredths: List<Long>): List<String> =
        if (hundredths.all { it % 100 == 0L }) {
            hundredths.map { number(it / 100) }
        } else {
            hundredths.map { String.format(Locale.ENGLISH, "%,d.%02d", it / 100, it % 100) }
        }

    /** `44.0k`, where there is little room. */
    fun brief(number: Long): String =
        when {
            number < 1000 -> number.toString()
            number < WITHOUT_DECIMAL -> String.format(Locale.ENGLISH, "%.1fk", number / 1000.0)
            else -> "${(number + 500) / 1000}k"
        }

    /** `ja` is Japanese. A language that Java doesn't know is shown as it is. */
    fun language(tag: String): String =
        Locale
            .forLanguageTag(tag)
            .getDisplayName(Locale.ENGLISH)
            .ifEmpty { tag }

    /** A day as the number of days since 1970. */
    fun day(day: Long): String = day(LocalDate.ofEpochDay(day))

    fun day(day: LocalDate): String = DAY_PATTERN.format(day)

    /** `14 Jun 2030` */
    fun someDay(day: Long): String = SHORT_MONTH_PATTERN.format(LocalDate.ofEpochDay(day))

    fun month(month: YearMonth): String = MONTH_PATTERN.format(month)

    /** `9–12 June 2030` */
    fun days(
        first: Long,
        last: Long,
    ): String {
        val from = LocalDate.ofEpochDay(first)
        val to = LocalDate.ofEpochDay(last)
        return when {
            from == to -> day(to)
            YearMonth.from(from) == YearMonth.from(to) -> "${from.dayOfMonth}–${day(to)}"
            else -> "${day(from)} – ${day(to)}"
        }
    }

    /** Days that follow each other are written as one. */
    fun ranges(days: List<Long>): List<String> {
        val ranges = ArrayList<DayRange>()
        for (day in days.sorted()) {
            if (ranges.lastOrNull()?.last == day - 1) {
                ranges[ranges.lastIndex] = DayRange(ranges.last().first, day)
            } else {
                ranges += DayRange(day, day)
            }
        }
        return ranges.map { days(it.first, it.last) }
    }

    fun dayOf(millis: Long): String = day(findDate(millis))

    /** `2030-06-14`, for tables and files. */
    fun shortDay(day: Long): String = LocalDate.ofEpochDay(day).toString()

    fun shortDayOf(millis: Long): String = findDate(millis).toString()

    fun time(millis: Long): String = TIME_PATTERN.format(Instant.ofEpochMilli(millis))

    fun ago(
        millis: Long,
        now: Long,
    ): String {
        val since = Duration.ofMillis(now - millis)
        return when {
            since.toMinutes() < 1 -> "just now"
            since.toHours() < 1 -> "${count(since.toMinutes(), "minute")} ago"
            since.toDays() < 1 -> "${count(since.toHours(), "hour")} ago"
            else -> "${count(since.toDays(), "day")} ago"
        }
    }

    private fun findDate(millis: Long): LocalDate = LocalDate.ofInstant(Instant.ofEpochMilli(millis), ZONE)

    private data class DayRange(
        val first: Long,
        val last: Long,
    )
}
