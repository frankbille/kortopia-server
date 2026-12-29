package dk.frankbille.kortopia.server.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class FormatTest {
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
    fun `times are in Berlin, and how long ago is in words`() {
        val time = Instant.parse("2030-06-15T12:00:00Z").toEpochMilli()
        assertThat(Format.time(time)).isEqualTo("15 June 2030, 14:00")
        assertThat(Format.time(Instant.parse("2030-12-31T23:30:00Z").toEpochMilli())).isEqualTo("1 January 2031, 00:30")
        fun after(passed: Duration) = Format.ago(time, time + passed.toMillis())
        assertThat(listOf(Duration.ofSeconds(-5), Duration.ofSeconds(59), Duration.ofMinutes(1), Duration.ofHours(3), Duration.ofHours(47), Duration.ofDays(400)).map(::after))
            .containsExactly("just now", "just now", "1 minute ago", "3 hours ago", "1 day ago", "400 days ago")
    }

    @Test
    fun `the disk is nearly full under a gigabyte or a twentieth`() {
        val gigabyte = 1_000_000_000L
        assertThat(isNearlyFull(gigabyte, 10 * gigabyte)).isFalse()
        assertThat(isNearlyFull(gigabyte - 1, 10 * gigabyte)).isTrue()
        assertThat(isNearlyFull(5 * gigabyte, 100 * gigabyte)).isFalse()
        assertThat(isNearlyFull(5 * gigabyte - 1, 100 * gigabyte)).isTrue()
        assertThat(problems(1, 1, emptyList(), gigabyte / 2, 10 * gigabyte)).containsExactly("The disk is nearly full: 500.0 MB is free")
    }

    @Test
    fun `a share is only all when nothing is missing`() {
        val shares = listOf(0L to 0L, 5L to 0L, 0L to 5L, 1L to 200L, 1L to 100L, 199L to 200L, 200L to 200L, 201L to 200L)
        assertThat(shares.map { (part, whole) -> Format.share(part, whole) }).containsExactly("", "", "0%", "under 1%", "1%", "99%", "100%", "100%")
    }

    @Test
    fun `amounts and languages`() {
        assertThat(listOf(0L, 5L, 100L, 123_456L).map { Format.amount(it, "EUR") }).containsExactly("0.00 EUR", "0.05 EUR", "1.00 EUR", "1,234.56 EUR")
        assertThat(listOf("en", "ja", "zh-tw", "qq").map(Format::language)).containsExactly("English", "Japanese", "Chinese (Taiwan)", "qq")
    }
}
