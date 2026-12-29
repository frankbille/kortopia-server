package dk.frankbille.kortopia.server.rate

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/** Which days the bank publishes rates on. */
class BankCalendarTest {

    @Test
    fun `no day is waited for when the banks are closed`() {
        fun findNewest(evening: String) =
            BankCalendar.findNewestPublishedDay(Instant.parse("${evening}T20:00:00Z")).toString()

        // New Year, Easter in three years, the first of May and Christmas.
        val closed =
            mapOf(
                "2030-01-01" to "2029-12-31",
                "2030-04-19" to "2030-04-18",
                "2030-04-22" to "2030-04-18",
                "2027-03-26" to "2027-03-25",
                "2027-03-29" to "2027-03-25",
                "2026-04-03" to "2026-04-02",
                "2026-04-06" to "2026-04-02",
                "2030-05-01" to "2030-04-30",
                "2030-12-25" to "2030-12-24",
                "2030-12-26" to "2030-12-24",
            )
        for ((day, before) in closed) assertThat(findNewest(day)).describedAs(day).isEqualTo(before)
        for (open in listOf(
            "2030-12-24",
            "2030-12-31",
            "2030-04-18",
            "2030-04-23",
            "2030-12-27",
        )) {
            assertThat(findNewest(open)).isEqualTo(open)
        }

        assertThat(LocalDate.parse(findNewest("2030-06-16"))).isEqualTo(LocalDate.parse("2030-06-14"))
    }
}
