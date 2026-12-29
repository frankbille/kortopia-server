package dk.frankbille.kortopia.contract.kept

import dk.frankbille.kortopia.contract.http.Answer
import org.assertj.core.api.Assertions.assertThat

/**
 * For comparing a refusal of too many attempts, where the seconds to wait depend on how fast the tests run.
 * It is a [KeptAnswers] of its own, so that the number isn't hidden anywhere else.
 *
 * @param window the longest there can be to wait, in seconds
 */
fun keptWithoutTheSeconds(
    answer: Answer,
    window: Int,
): KeptAnswers {
    val seconds = answer.header("Retry-After") ?: error("There is no Retry-After in $answer")
    assertThat(seconds.toInt()).isBetween(window - 59, window)
    return KeptAnswers().also { it.call(seconds, "seconds") }
}
