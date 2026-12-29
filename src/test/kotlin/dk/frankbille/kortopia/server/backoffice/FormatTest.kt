package dk.frankbille.kortopia.server.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class FormatTest {

    @Nested
    inner class Numbers {

        @Test
        fun `numbers and counts`() {
            assertThat(Format.number(0)).isEqualTo("0")
            assertThat(Format.number(1_234_567)).isEqualTo("1,234,567")
            assertThat(Format.count(1, "card")).isEqualTo("1 card")
            assertThat(Format.count(2000, "card")).isEqualTo("2,000 cards")
            assertThat(Format.about(15_234_567)).isEqualTo("about 15.2 million")
            assertThat(Format.about(999_600)).isEqualTo("about 1.0 million")
            assertThat(Format.about(312_499)).isEqualTo("about 312,000")
            assertThat(Rows(200_000, atLeast = true).text).isEqualTo("more than 200,000")
        }

        @Test
        fun `sizes`() {
            assertThat(listOf(0L, 1L, 999L, 1000L, 999_999L, 1_200_000_000L, 2_500_000_000_000L).map(Format::size))
                .containsExactly("0 bytes", "1 byte", "999 bytes", "1.0 KB", "1.0 MB", "1.2 GB", "2.5 TB")
        }

        @Test
        fun `a share is only all when nothing is missing`() {
            val shares =
                listOf(
                    0L to 0L,
                    5L to 0L,
                    0L to 5L,
                    1L to 200L,
                    1L to 100L,
                    199L to 200L,
                    200L to 200L,
                    201L to 200L,
                )
            assertThat(
                shares.map { (part, whole) ->
                    Format.share(part, whole)
                },
            ).containsExactly("", "", "0%", "under 1%", "1%", "99%", "100%", "100%")
        }

        @Test
        fun `amounts and languages`() {
            assertThat(
                listOf(0L, 5L, 100L, 123_456L).map {
                    Format.amount(it, "EUR")
                },
            ).containsExactly("0.00 EUR", "0.05 EUR", "1.00 EUR", "1,234.56 EUR")
            assertThat(
                listOf("en", "ja", "zh-tw", "qq").map(Format::language),
            ).containsExactly("English", "Japanese", "Chinese (Taiwan)", "qq")
        }

        @Test
        fun `a change has a sign, and a percent of it too`() {
            assertThat(
                listOf(123_456L, 0L, -5L).map {
                    Format.change(it, "EUR")
                },
            ).containsExactly("+1,234.56 EUR", "0.00 EUR", "−0.05 EUR")
            val changes =
                listOf(
                    100L to 150L,
                    200L to 100L,
                    100L to 0L,
                    100L to 1100L,
                    1L to 2001L,
                    0L to 5L,
                    0L to 0L,
                    7L to 7L,
                    100_000L to 100_001L,
                    100_000L to 99_999L,
                    1000L to 1001L,
                )
            assertThat(changes.map { (before, now) -> Format.percent(before, now) })
                .containsExactly(
                    "+50.0%",
                    "−50.0%",
                    "−100%",
                    "+1,000%",
                    "+200,000%",
                    "from nothing",
                    "0.0%",
                    "0.0%",
                    "0.0%",
                    "0.0%",
                    "+0.1%",
                )
        }

        @Test
        fun `a scale has decimals on all or none, and large numbers are written short`() {
            assertThat(Format.scale(listOf(200_000, 100_000, 0))).containsExactly("2,000", "1,000", "0")
            assertThat(Format.scale(listOf(100, 50, 0))).containsExactly("1.00", "0.50", "0.00")
            assertThat(
                listOf(0L, 999L, 1000L, 44_000L, 99_949L, 99_950L, 250_400L).map(Format::brief),
            ).containsExactly("0", "999", "1.0k", "44.0k", "99.9k", "100k", "250k")
        }

        @Test
        fun `an amount said roughly has two digits, and very little is just under ten`() {
            val amounts = listOf(0L, 949L, 950L, 999L, 1000L, 9_949L, 99_500L, 123_456L, 123_456_789L)
            assertThat(amounts.map { Format.roughly(it, "EUR") }).containsExactly(
                "under 10 EUR",
                "under 10 EUR",
                "about 10 EUR",
                "about 10 EUR",
                "about 10 EUR",
                "about 99 EUR",
                "about 1,000 EUR",
                "about 1,200 EUR",
                "about 1,200,000 EUR",
            )
            assertThat(Format.roughly(12_345_600, "JPY")).isEqualTo("about 120,000 JPY")
            assertThat(Format.roughly(500, "JPY")).isEqualTo("under 10 JPY")
        }
    }

    @Nested
    inner class Times {

        @Test
        fun `times are in Berlin, and how long ago is in words`() {
            val time = Instant.parse("2030-06-15T12:00:00Z").toEpochMilli()
            assertThat(Format.time(time)).isEqualTo("15 June 2030, 14:00")
            assertThat(
                Format.time(Instant.parse("2030-12-31T23:30:00Z").toEpochMilli()),
            ).isEqualTo("1 January 2031, 00:30")

            fun after(passed: Duration) = Format.ago(time, time + passed.toMillis())
            assertThat(
                listOf(
                    Duration.ofSeconds(-5),
                    Duration.ofSeconds(59),
                    Duration.ofMinutes(1),
                    Duration.ofHours(3),
                    Duration.ofHours(47),
                    Duration.ofDays(400),
                ).map(::after),
            ).containsExactly("just now", "just now", "1 minute ago", "3 hours ago", "1 day ago", "400 days ago")
        }

        @Test
        fun `days that follow each other are written as one`() {
            fun day(text: String) = LocalDate.parse(text).toEpochDay()
            assertThat(Format.days(day("2030-06-09"), day("2030-06-09"))).isEqualTo("9 June 2030")
            assertThat(Format.days(day("2030-06-09"), day("2030-06-12"))).isEqualTo("9–12 June 2030")
            assertThat(Format.days(day("2029-12-30"), day("2030-01-02")))
                .isEqualTo("30 December 2029 – 2 January 2030")
            assertThat(Format.someDay(day("2030-06-14"))).isEqualTo("14 Jun 2030")
            assertThat(Format.ranges(emptyList())).isEmpty()
            assertThat(
                Format.ranges(listOf("2030-06-10", "2030-06-04", "2030-06-09").map(::day)),
            ).containsExactly("4 June 2030", "9–10 June 2030")
        }

        @Test
        fun `how long something took is in the unit that fits`() {
            val times =
                listOf(
                    0L,
                    999L,
                    1000L,
                    1700L,
                    59_949L,
                    59_950L,
                    90_000L,
                    3_569_999L,
                    3_600_000L,
                    3_660_000L,
                    7_500_000L,
                )
            assertThat(times.map(Format::took)).containsExactly(
                "0 ms",
                "999 ms",
                "1.0 seconds",
                "1.7 seconds",
                "59.9 seconds",
                "1 minute",
                "2 minutes",
                "59 minutes",
                "1 hour 0 minutes",
                "1 hour 1 minute",
                "2 hours 5 minutes",
            )
        }

        @Test
        fun `just under an hour isn't said to be no hours`() {
            assertThat(listOf(3_570_000L, 3_599_999L).map(Format::took)).noneMatch { it.startsWith("0 ") }
        }
    }

    @Nested
    inner class Disk {

        @Test
        fun `the disk is nearly full under a gigabyte or a twentieth`() {
            val gigabyte = 1_000_000_000L
            assertThat(isNearlyFull(gigabyte, 10 * gigabyte)).isFalse()
            assertThat(isNearlyFull(gigabyte - 1, 10 * gigabyte)).isTrue()
            assertThat(isNearlyFull(5 * gigabyte, 100 * gigabyte)).isFalse()
            assertThat(isNearlyFull(5 * gigabyte - 1, 100 * gigabyte)).isTrue()
            assertThat(
                problems(1, 1, emptyList(), gigabyte / 2, 10 * gigabyte),
            ).containsExactly("The disk is nearly full: 500.0 MB is free")
        }
    }
}
