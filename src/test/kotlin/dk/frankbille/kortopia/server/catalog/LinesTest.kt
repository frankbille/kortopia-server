package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.fixture.read
import dk.frankbille.kortopia.server.web.ApiException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class LinesTest {
    private fun read(text: String, limits: Limits = Limits()) =
        Delivered.lines(text.byteInputStream(), limits).map { Triple(it.number, it.text, it.tooLong) }.toList()

    @Test
    fun `blank lines are skipped but counted`() {
        assertThat(read("\uFEFFa\n\n  \r\nb\r\nc")).containsExactly(Triple(1, "a", false), Triple(4, "b\r", false), Triple(5, "c", false))
    }

    @Test
    fun `a long line is given up, and the next one is read`() {
        val long = "x".repeat(200_000)

        assertThat(read("12345\n123456\n$long\nlast", Limits(line = 5)))
            .containsExactly(Triple(1, "12345", false), Triple(2, null, true), Triple(3, null, true), Triple(4, "last", false))
        assertThat(read(long, Limits(line = 5))).containsExactly(Triple(1, null, true))
    }

    @Test
    fun `stops at too many bytes or lines`() {
        for (limits in listOf(Limits(bytes = 5), Limits(lines = 2))) {
            assertThatThrownBy { read("a\nb\nc\n", limits) }.isInstanceOfSatisfying(ApiException::class.java) {
                assertThat(it.code).isEqualTo("too_large")
            }
        }
    }

    @Test
    fun `puts the pictures and details into a card`() {
        val sha = "0123456789abcdef".repeat(4)

        assertThat(cardJson("""{"id":"a"}""", null, null)).isEqualTo("""{"id":"a","images":{}}""")
        assertThat(cardJson("""{"id":"a"}""", sha, null, """{"extra":{"a":{}}}"""))
            .isEqualTo("""{"id":"a","images":{"small":"0123456789abcdef"},"extra":{"a":{}}}""")
        assertThat(cardJson("""{"id":"}"}""", sha, sha))
            .isEqualTo("""{"id":"}","images":{"small":"0123456789abcdef","large":"0123456789abcdef"}}""")
        assertThat(fieldsOf("""{"extra":{"a":{}}}""")).isEqualTo(""""extra":{"a":{}}""")
    }
}
