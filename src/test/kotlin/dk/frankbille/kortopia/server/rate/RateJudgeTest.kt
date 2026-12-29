package dk.frankbille.kortopia.server.rate

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** Which days of a file are believed. Everything here is made up. */
class RateJudgeTest {

    private val today = LocalDate.parse("2030-06-15")

    private fun buildDay(
        day: Int,
        vararg changed: Pair<String, String?>,
    ): Pair<String, Map<String, String>> {
        val rates = LinkedHashMap(USUAL)
        for ((currency, rate) in changed) if (rate == null) rates.remove(currency) else rates[currency] = rate
        return "2030-06-$day" to rates
    }

    private fun read(text: String) = BankFileReader.read(text.byteInputStream())

    private fun readDays(vararg days: Pair<String, Map<String, String>>) = read(bankXml(days.toList()))

    /** What we have: two good days. */
    private val saved = readDays(buildDay(11), buildDay(12))

    /** The days that are saved from a file with these days. */
    private fun findBelievedDays(
        vararg file: Pair<String, Map<String, String>>,
        have: List<DailyRates> = saved,
    ) = RateJudge.judge(readDays(*file), have, today).newDays.map { it.day.dayOfMonth }

    private val broken =
        listOf(
            "DKK" to null,
            "USD" to null,
            "JPY" to null,
            "DKK" to "80",
            "DKK" to "0.8",
            "JPY" to "2000",
            "JPY" to "20",
            "DKK" to "0",
            "DKK" to "-8",
            "DKK" to "N/A",
            "DKK" to "1E9",
            "DKK" to "",
            "JPY" to "0",
            "JPY" to "N/A",
        )

    @Nested
    inner class DaysThatAreWrong {

        @Test
        fun `a newest day that is wrong is left out, and replaces nothing`() {
            for (change in broken) {
                assertThat(
                    findBelievedDays(buildDay(11), buildDay(12), buildDay(13, change)),
                ).describedAs("a new day, $change").isEmpty()
                assertThat(
                    findBelievedDays(buildDay(11), buildDay(12, change)),
                ).describedAs("the day we have, $change").isEmpty()
            }
        }

        @Test
        fun `a day that hasn't been yet is left out`() {
            val judged = RateJudge.judge(readDays(buildDay(11), buildDay(12), buildDay(13), buildDay(20)), saved, today)

            assertThat(judged.newDays.map { it.day.dayOfMonth }).containsExactly(13)
            assertThat(judged.refusals).hasSize(1)
        }

        @Test
        fun `without the krone or the dollar a day is never believed`() {
            for (currency in listOf("DKK", "USD")) {
                assertThat(
                    findBelievedDays(
                        buildDay(11),
                        buildDay(12),
                        buildDay(13, currency to null),
                        buildDay(
                            14,
                            currency to null,
                        ),
                    ),
                ).isEmpty()
                assertThat(findBelievedDays(buildDay(13, currency to null), buildDay(14))).containsExactly(14)
            }
            assertThat(
                findBelievedDays(buildDay(13, "DKK" to null), buildDay(14, "DKK" to null), have = emptyList()),
            ).isEmpty()
        }

        @Test
        fun `another currency that is gone, or a rate that is far, is believed when the next day says the same`() {
            for (change in listOf("JPY" to null, "DKK" to "10", "JPY" to "100")) {
                assertThat(findBelievedDays(buildDay(13, change)))
                    .describedAs("$change alone")
                    .isEmpty()
                assertThat(
                    findBelievedDays(buildDay(13, change), buildDay(14, change)),
                ).describedAs("$change twice").containsExactly(13, 14)
            }
        }

        @Test
        fun `a rate that is far for one day is left out, and the days around it are saved`() {
            assertThat(
                findBelievedDays(buildDay(11), buildDay(12), buildDay(13), buildDay(14, "DKK" to "80"), buildDay(15)),
            ).containsExactly(13, 15)
        }

        @Test
        fun `a currency that is missing for one day only is a mistake, and that day is left out`() {
            assertThat(findBelievedDays(buildDay(13, "JPY" to null), buildDay(14))).containsExactly(14)
        }

        @Test
        fun `a file that is far from what we know about an older day is refused as a whole`() {
            val other = arrayOf("DKK" to "80")
            assertThatThrownBy {
                findBelievedDays(buildDay(11, *other), buildDay(12, *other), buildDay(13, *other), buildDay(14, *other))
            }.isInstanceOf(StrangeRatesException::class.java)
                .hasMessageContaining("2030-06-11")
        }
    }

    @Nested
    inner class WhatIsBelieved {

        @Test
        fun `on a new server the first day is compared with the one after`() {
            for (change in listOf("JPY" to null, "JPY" to "2000")) {
                assertThat(
                    findBelievedDays(buildDay(11, change), buildDay(12), buildDay(13), have = emptyList()),
                ).describedAs("$change").containsExactly(12, 13)
            }
            assertThat(
                findBelievedDays(buildDay(11), buildDay(12), buildDay(13, "JPY" to "2000"), have = emptyList()),
            ).containsExactly(11, 12)
            assertThat(
                findBelievedDays(buildDay(11), have = emptyList()),
            ).describedAs("nothing to compare with").containsExactly(11)
        }

        @Test
        fun `the newest day can be corrected, and an older one is never changed`() {
            assertThat(findBelievedDays(buildDay(11), buildDay(12, "DKK" to "8.01"))).containsExactly(12)
            assertThat(
                findBelievedDays(buildDay(10, "DKK" to "8.01"), buildDay(11, "DKK" to "8.01"), buildDay(12)),
            ).isEmpty()
            assertThat(findBelievedDays(buildDay(11, "DKK" to "8.01"), buildDay(12), buildDay(13))).containsExactly(13)
        }

        @Test
        fun `a zero more at the end is nothing new`() {
            val have = readDays(buildDay(11, "DKK" to "4.443"), buildDay(12, "DKK" to "4.443"))

            assertThat(
                findBelievedDays(buildDay(11, "DKK" to "4.4430"), buildDay(12, "DKK" to "4.4430"), have = have),
            ).isEmpty()
            assertThat(findBelievedDays(buildDay(11), buildDay(12, "JPY" to "200.00"))).isEmpty()
        }

        @Test
        fun `ten per cent in a day is believed, and a little more isn't`() {
            val have = readDays(buildDay(11, "DKK" to "10"), buildDay(12, "DKK" to "10"))

            assertThat(findBelievedDays(buildDay(13, "DKK" to "11"), have = have)).containsExactly(13)
            assertThat(findBelievedDays(buildDay(13, "DKK" to "11.001"), have = have)).isEmpty()
            assertThat(findBelievedDays(buildDay(13, "DKK" to "9.091"), have = have)).containsExactly(13)
            assertThat(findBelievedDays(buildDay(13, "DKK" to "9.09"), have = have)).isEmpty()
        }
    }
}
