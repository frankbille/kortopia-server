package dk.frankbille.kortopia.server.rates

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.time.LocalDate

/** Which days of a file are believed. Everything here is made up. */
class JudgeTest {
    private val today = LocalDate.parse("2030-06-15")

    private fun day(day: Int, vararg changed: Pair<String, String?>): Pair<String, Map<String, String>> {
        val rates = LinkedHashMap(USUAL)
        for ((currency, rate) in changed) if (rate == null) rates.remove(currency) else rates[currency] = rate
        return "2030-06-$day" to rates
    }

    private fun read(text: String) = RateFile.read(text.byteInputStream())
    private fun days(vararg days: Pair<String, Map<String, String>>) = read(bankXml(days.toList()))

    /** What we have: two good days. */
    private val saved = days(day(11), day(12))

    /** The days that are saved from a file with these days. */
    private fun believed(vararg file: Pair<String, Map<String, String>>, have: List<RateDay> = saved) =
        judge(days(*file), have, today).new.map { it.day.dayOfMonth }

    private val broken = listOf(
        "DKK" to null, "USD" to null, "JPY" to null, "DKK" to "80", "DKK" to "0.8", "JPY" to "2000", "JPY" to "20",
        "DKK" to "0", "DKK" to "-8", "DKK" to "N/A", "DKK" to "1E9", "DKK" to "", "JPY" to "0", "JPY" to "N/A",
    )

    @Test
    fun `a newest day that is wrong is left out, and replaces nothing`() {
        for (change in broken) {
            assertThat(believed(day(11), day(12), day(13, change))).describedAs("a new day, $change").isEmpty()
            assertThat(believed(day(11), day(12, change))).describedAs("the day we have, $change").isEmpty()
        }
    }

    @Test
    fun `a file that can't be read gives nothing`() {
        val good = bankXml(listOf(day(12), day(13)))
        val twice = good.replace("<Cube currency=\"USD\"", "<Cube currency=\"DKK\" rate=\"8.1\"/><Cube currency=\"USD\"")
        val files = mapOf(
            "not XML" to "The bank is closed today", "nothing" to "", "half a file" to good.substring(0, good.length / 2),
            "no days" to bankXml(emptyList()), "a day twice" to bankXml(listOf(day(13), day(13, "DKK" to "8.1"))), "a currency twice" to twice,
        )
        for ((name, file) in files) assertThatThrownBy { read(file) }.describedAs(name).isInstanceOf(StrangeRates::class.java)
    }

    @Test
    fun `a file can't make the server read another file`() {
        val secret = Files.createTempFile("kortopia-test", ".xml")
        try {
            Files.writeString(secret, """<Cube currency="GBP" rate="0.8"/>""")
            for (other in listOf(secret.toUri().toString(), "file:///etc/hosts")) {
                val file = bankXml(listOf(day(13))).replace("?>\n", "?>\n<!DOCTYPE x [<!ENTITY other SYSTEM \"$other\">]>\n")
                    .replace("<Cube time=\"2030-06-13\">", "<Cube time=\"2030-06-13\">&other;")
                val result = runCatching { read(file) }

                result.onSuccess { days -> assertThat(days.single().rates).doesNotContainKey("GBP") }
                result.onFailure { assertThat(it).isInstanceOf(StrangeRates::class.java).hasMessageNotContaining("localhost") }
            }
        } finally {
            Files.delete(secret)
        }
    }

    @Test
    fun `a day that hasn't been yet is left out`() {
        val judged = judge(days(day(11), day(12), day(13), day(20)), saved, today)

        assertThat(judged.new.map { it.day.dayOfMonth }).containsExactly(13)
        assertThat(judged.refused).hasSize(1)
    }

    @Test
    fun `without the krone or the dollar a day is never believed`() {
        for (currency in listOf("DKK", "USD")) {
            assertThat(believed(day(11), day(12), day(13, currency to null), day(14, currency to null))).isEmpty()
            assertThat(believed(day(13, currency to null), day(14))).containsExactly(14)
        }
        assertThat(believed(day(13, "DKK" to null), day(14, "DKK" to null), have = emptyList())).isEmpty()
    }

    @Test
    fun `another currency that is gone, or a rate that is far, is believed when the next day says the same`() {
        for (change in listOf("JPY" to null, "DKK" to "10", "JPY" to "100")) {
            assertThat(believed(day(13, change))).describedAs("$change alone").isEmpty()
            assertThat(believed(day(13, change), day(14, change))).describedAs("$change twice").containsExactly(13, 14)
        }
    }

    @Test
    fun `a rate that is far for one day is left out, and the days around it are saved`() {
        assertThat(believed(day(11), day(12), day(13), day(14, "DKK" to "80"), day(15))).containsExactly(13, 15)
    }

    @Test
    fun `a currency that is missing for one day only is a mistake, and that day is left out`() {
        assertThat(believed(day(13, "JPY" to null), day(14))).containsExactly(14)
    }

    @Test
    fun `on a new server the first day is compared with the one after`() {
        for (change in listOf("JPY" to null, "JPY" to "2000")) {
            assertThat(believed(day(11, change), day(12), day(13), have = emptyList())).describedAs("$change").containsExactly(12, 13)
        }
        assertThat(believed(day(11), day(12), day(13, "JPY" to "2000"), have = emptyList())).containsExactly(11, 12)
        assertThat(believed(day(11), have = emptyList())).describedAs("nothing to compare with").containsExactly(11)
    }

    @Test
    fun `the newest day can be corrected, and an older one is never changed`() {
        assertThat(believed(day(11), day(12, "DKK" to "8.01"))).containsExactly(12)
        assertThat(believed(day(10, "DKK" to "8.01"), day(11, "DKK" to "8.01"), day(12))).isEmpty()
        assertThat(believed(day(11, "DKK" to "8.01"), day(12), day(13))).containsExactly(13)
    }

    @Test
    fun `a file that is far from what we know about an older day is refused as a whole`() {
        val other = arrayOf("DKK" to "80")
        assertThatThrownBy { believed(day(11, *other), day(12, *other), day(13, *other), day(14, *other)) }
            .isInstanceOf(StrangeRates::class.java).hasMessageContaining("2030-06-11")
    }

    @Test
    fun `a zero more at the end is nothing new`() {
        val have = days(day(11, "DKK" to "4.443"), day(12, "DKK" to "4.443"))

        assertThat(believed(day(11, "DKK" to "4.4430"), day(12, "DKK" to "4.4430"), have = have)).isEmpty()
        assertThat(believed(day(11), day(12, "JPY" to "200.00"))).isEmpty()
    }

    @Test
    fun `ten per cent in a day is believed, and a little more isn't`() {
        val have = days(day(11, "DKK" to "10"), day(12, "DKK" to "10"))

        assertThat(believed(day(13, "DKK" to "11"), have = have)).containsExactly(13)
        assertThat(believed(day(13, "DKK" to "11.001"), have = have)).isEmpty()
        assertThat(believed(day(13, "DKK" to "9.091"), have = have)).containsExactly(13)
        assertThat(believed(day(13, "DKK" to "9.09"), have = have)).isEmpty()
    }
}
