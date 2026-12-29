package dk.frankbille.kortopia.server.rate

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId

private val FRANKFURT = ZoneId.of("Europe/Berlin")

/** The bank says "around 16:00". */
private val TIME_OF_PUBLISHING = LocalTime.of(16, 15)

private val CLOSED_EVERY_YEAR =
    setOf(
        MonthDay.of(1, 1),
        MonthDay.of(5, 1),
        MonthDay.of(12, 25),
        MonthDay.of(12, 26),
    )

/** Which days the bank publishes rates on. It goes by the time in Frankfurt. */
object BankCalendar {

    /** The date at the bank. */
    fun findDate(now: Instant): LocalDate = now.atZone(FRANKFURT).toLocalDate()

    /** The newest day that should have rates by now. */
    fun findNewestPublishedDay(now: Instant): LocalDate {
        val there = now.atZone(FRANKFURT)
        val daysBack = if (there.toLocalTime() < TIME_OF_PUBLISHING) 1L else 0L
        val last = there.toLocalDate().minusDays(daysBack)
        return generateSequence(last) { it.minusDays(1) }.first(::isPublishedOn)
    }

    /** Every working day but the six when the banks' payment system (T2) is closed. */
    private fun isPublishedOn(day: LocalDate): Boolean {
        if (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) return false
        if (MonthDay.from(day) in CLOSED_EVERY_YEAR) return false
        val easter = findEasterSunday(day.year)
        val goodFriday = easter.minusDays(2)
        val easterMonday = easter.plusDays(1)
        return day != goodFriday && day != easterMonday
    }

    /**
     * Easter Sunday, by the usual rule for the Gregorian calendar (Meeus, Jones and Butcher). a, b and c are called
     * that wherever the rule is written down: the year's place in the moon's 19 years, its century and its year in it.
     */
    private fun findEasterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val toFullMoon = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val toSunday = (32 + 2 * (b % 4) + 2 * (c / 4) - toFullMoon - c % 4) % 7
        val correction = (a + 11 * toFullMoon + 22 * toSunday) / 451
        val monthAndDay = toFullMoon + toSunday - 7 * correction + 114
        return LocalDate.of(year, monthAndDay / 31, monthAndDay % 31 + 1)
    }
}
