package dk.frankbille.kortopia.server.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class RememberedTest {
    @Test
    fun `short and ordinary text is unchanged`() {
        for (text in listOf("", "Pebblit in Moss Hollow", "en/moss1-001", "kp is not a key", "me @ home", "Ærø æøå 苔")) {
            assertThat(remembered(text, 100)).isEqualTo(text)
        }
    }

    @Test
    fun `keys of all three kinds are left out`() {
        for (prefix in listOf("kps_", "kpk_", "kpb_", "KPK_")) {
            assertThat(remembered("a ${prefix}AbC-123_xyz b", 100)).isEqualTo("a (a key) b")
        }
        assertThat(remembered("en/kpk_abc123", 100)).isEqualTo("en/(a key)")
    }

    @Test
    fun `a key or email that something unseen splits is still left out`() {
        assertThat(remembered("kp\u0000k_abc123", 100)).isEqualTo("(a key)")
        assertThat(remembered("kpk\u200B_abc123", 100)).isEqualTo("(a key)")
        assertThat(remembered("mira\u0001@example.org", 100)).isEqualTo("(an email)")
    }

    @Test
    fun `emails are left out`() {
        assertThat(remembered("write to mira.holm+cards@example.org now", 100)).isEqualTo("write to (an email) now")
        assertThat(remembered("<mira@example.org>, en/bo@example.org", 100)).isEqualTo("<(an email)>, en/(an email)")
    }

    @Test
    fun `control characters, direction marks and halves of characters are left out`() {
        assertThat(remembered("a\u0000b\nc\td\u007Fe\u0085f", 100)).isEqualTo("abcdef")
        assertThat(remembered("a\u202Eb\u200Fc\u2066d\u2069e\uFEFFf", 100)).isEqualTo("abcdef")
        assertThat(remembered("a\uD800b\uDC00c", 100)).isEqualTo("abc")
    }

    @Test
    fun `long text is cut to the most, without cutting a character in half`() {
        assertThat(remembered("abcde", 5)).isEqualTo("abcde")
        assertThat(remembered("abcdef", 5)).isEqualTo("abcd…")
        assertThat(remembered("a\uD83D\uDE00cd", 3)).isEqualTo("a\uD83D\uDE00…")
        assertThat(remembered("ab\uD83D\uDE00d", 3)).isEqualTo("ab…")
        assertThat(remembered("\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00", 3)).isEqualTo("\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00")
        assertThat(remembered("x".repeat(100_000), 200)).hasSize(200)
    }

    @Test
    fun `a very long text takes no time`() {
        val begin = System.nanoTime()
        for (text in listOf("y".repeat(1_000_000), "y@".repeat(500_000), "kpk_".repeat(250_000))) assertThat(remembered(text, 200).length).isLessThanOrEqualTo(200)
        assertThat(System.nanoTime() - begin).isLessThan(2_000_000_000)
    }
}
