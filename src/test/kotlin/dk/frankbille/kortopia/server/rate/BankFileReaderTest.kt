package dk.frankbille.kortopia.server.rate

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.nio.file.Files

/** Everything here is made up. */
class BankFileReaderTest {

    private fun buildDay(
        day: Int,
        vararg changed: Pair<String, String>,
    ): Pair<String, Map<String, String>> = "2030-06-$day" to USUAL + changed

    private fun read(text: String) = BankFileReader.read(text.byteInputStream())

    @Test
    fun `a file that can't be read gives nothing`() {
        val good = bankXml(listOf(buildDay(12), buildDay(13)))
        val twice =
            good.replace(
                "<Cube currency=\"USD\"",
                "<Cube currency=\"DKK\" rate=\"8.1\"/><Cube currency=\"USD\"",
            )
        val files =
            mapOf(
                "not XML" to "The bank is closed today",
                "nothing" to "",
                "half a file" to good.substring(0, good.length / 2),
                "no days" to bankXml(emptyList()),
                "a day twice" to bankXml(listOf(buildDay(13), buildDay(13, "DKK" to "8.1"))),
                "a currency twice" to twice,
            )
        for ((name, file) in files) {
            assertThatThrownBy {
                read(file)
            }.describedAs(name).isInstanceOf(StrangeRatesException::class.java)
        }
    }

    @Test
    fun `a file can't make the server read another file`() {
        val secret = Files.createTempFile("kortopia-test", ".xml")
        try {
            Files.writeString(secret, """<Cube currency="GBP" rate="0.8"/>""")
            for (other in listOf(secret.toUri().toString(), "file:///etc/hosts")) {
                val file =
                    bankXml(listOf(buildDay(13)))
                        .replace("?>\n", "?>\n<!DOCTYPE x [<!ENTITY other SYSTEM \"$other\">]>\n")
                        .replace("<Cube time=\"2030-06-13\">", "<Cube time=\"2030-06-13\">&other;")
                val result = runCatching { read(file) }

                result.onSuccess { days -> assertThat(days.single().rates).doesNotContainKey("GBP") }
                result.onFailure {
                    assertThat(
                        it,
                    ).isInstanceOf(StrangeRatesException::class.java).hasMessageNotContaining("localhost")
                }
            }
        } finally {
            Files.delete(secret)
        }
    }
}
