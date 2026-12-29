package dk.frankbille.kortopia.server.card

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class CardJsonTest {

    @Test
    fun `puts the pictures and details into a card`() {
        val checksum = "0123456789abcdef".repeat(4)

        assertThat(cardJson("""{"id":"a"}""", null, null)).isEqualTo("""{"id":"a","images":{}}""")
        assertThat(cardJson("""{"id":"a"}""", checksum, null, """{"extra":{"a":{}}}"""))
            .isEqualTo("""{"id":"a","images":{"small":"0123456789abcdef"},"extra":{"a":{}}}""")
        assertThat(cardJson("""{"id":"}"}""", checksum, checksum))
            .isEqualTo("""{"id":"}","images":{"small":"0123456789abcdef","large":"0123456789abcdef"}}""")
        assertThat(fieldsOf("""{"extra":{"a":{}}}""")).isEqualTo(""""extra":{"a":{}}""")
    }
}
