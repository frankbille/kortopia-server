package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.fixture.read
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class DeliveryLineReaderTest {

    private fun read(
        text: String,
        limits: DeliveryLimits = DeliveryLimits(),
    ) = DeliveryLineReader(
        text.byteInputStream(),
        limits,
    ).readLines().map { Triple(it.number, it.text, it.isTooLong) }.toList()

    @Test
    fun `blank lines are skipped but counted`() {
        assertThat(
            read("\uFEFFa\n\n  \r\nb\r\nc"),
        ).containsExactly(Triple(1, "a", false), Triple(4, "b\r", false), Triple(5, "c", false))
    }

    @Test
    fun `a long line is given up, and the next one is read`() {
        val long = "x".repeat(200_000)

        assertThat(read("12345\n123456\n$long\nlast", DeliveryLimits(bytesOfALine = 5)))
            .containsExactly(
                Triple(1, "12345", false),
                Triple(2, null, true),
                Triple(3, null, true),
                Triple(4, "last", false),
            )
        assertThat(read(long, DeliveryLimits(bytesOfALine = 5))).containsExactly(Triple(1, null, true))
    }

    @Test
    fun `stops at too many bytes or lines`() {
        for (limits in listOf(DeliveryLimits(bytes = 5), DeliveryLimits(lines = 2))) {
            assertThatThrownBy {
                read(
                    "a\nb\nc\n",
                    limits,
                )
            }.isInstanceOfSatisfying(DeliveryTooLargeException::class.java) {
                assertThat(it.errorCode).isEqualTo(ErrorCode.TOO_LARGE)
            }
        }
    }
}
