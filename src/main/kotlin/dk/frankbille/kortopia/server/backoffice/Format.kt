package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.portfolio.ZONE
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How numbers, sizes and times are written on the pages, where it is `format`. Times are in the zone that a day of prices is in. */
object Format {
    private val dayText = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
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

    /** `ja` is Japanese. A language that Java doesn't know is shown as it is. */
    fun language(tag: String): String = Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH).ifEmpty { tag }

    /** A day as the number of days since 1970. */
    fun day(day: Long): String = day(LocalDate.ofEpochDay(day))

    fun day(day: LocalDate): String = dayText.format(day)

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
