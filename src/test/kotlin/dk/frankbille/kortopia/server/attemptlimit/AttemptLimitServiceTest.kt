package dk.frankbille.kortopia.server.attemptlimit

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class AttemptLimitServiceTest {

    private val attempts = AttemptLimitService(Clock.fixed(Instant.parse("2030-06-15T12:00:00Z"), ZoneOffset.UTC))

    /** A wrong password. False if it was stopped before it was tried. */
    private fun guess(
        login: String,
        address: String,
    ): Boolean =
        try {
            attempts.beginAttempt(attempts.findSignInLimits(login, address))
            true
        } catch (_: TooManyAttemptsException) {
            false
        }

    @Test
    fun `one address can't lock a user out`() {
        assertThat((1..500).count { guess("mira", "10.0.0.1") }).isEqualTo(10)
        assertThat(guess("mira", "10.0.0.2")).isTrue()
    }

    @Test
    fun `many addresses together are stopped, but not where the user has signed in before`() {
        attempts.rememberSignIn("mira", "10.9.9.9", attempts.findSignInLimits("mira", "10.9.9.9"))
        assertThat((1..300).count { guess("mira", "10.0.1.$it") }).isEqualTo(100)
        assertThat(guess("mira", "10.9.9.9")).isTrue()
        assertThat(guess("somebody", "10.0.1.1")).isTrue()
    }

    @Test
    fun `very many names don't reset the limits`() {
        repeat(60) { guess("name $it", "10.0.0.1") }
        repeat(60) { guess("mira", "10.0.0.2") }
        for (number in 1..AttemptLimitService.MOST_KEYS) guess("name $number", "address $number")

        assertThat(guess("another", "10.0.0.1")).isFalse()
        assertThat(guess("mira", "10.0.0.2")).isFalse()
    }
}
