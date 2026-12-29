package dk.frankbille.kortopia.contract.kept

import dk.frankbille.kortopia.contract.http.Answer
import org.assertj.core.api.Assertions.assertThat
import java.security.MessageDigest
import java.util.Base64

/**
 * Compares answers with the kept ones: the status, the headers, and the body with every field, value and order.
 *
 * What is new each time is hidden by [Disguise]. Each test class has one of these, so that a name it gives to something is only its own.
 */
class KeptAnswers {

    private val disguise = Disguise()

    /** From now on, [value] is shown as `<name>`. For what is random, but has to be the same thing wherever it comes. */
    fun call(
        value: String,
        name: String,
    ) {
        disguise.call(value, name)
    }

    /** The user's id is random, and is also part of what their cursors are for. */
    fun callUser(
        id: String,
        name: String,
    ) {
        disguise.call(id, "$name's id")
        disguise.call(scope("portfolio $id"), "$name's portfolio")
        disguise.call(scope("values $id"), "$name's values")
    }

    /** @param name the path under `kept/answers`, as [KeptFile] says */
    fun compare(
        name: String,
        answer: Answer,
    ) {
        checkWhatEveryAnswerHas(answer)
        write(name, answer)
    }

    /**
     * For a request that is refused before it gets as far as the rules for who may do what, such as one that is
     * too large. Such an answer has none of the headers that the others have.
     */
    fun compareRefusedAtOnce(
        name: String,
        answer: Answer,
    ) {
        for (header in ON_EVERY_ANSWER.keys) {
            assertThat(answer.header(header)).describedAs("$header in $answer").isNull()
        }
        write(name, answer)
    }

    private fun write(
        name: String,
        answer: Answer,
    ) {
        KeptFile("answers/$name").compare(
            buildString {
                appendLine(disguise.hide(answer.request))
                appendLine()
                appendLine(answer.status)
                for ((header, values) in answer.headers.toSortedMap()) {
                    if (header !in NOT_COMPARED && header !in ON_EVERY_ANSWER) {
                        values.forEach { appendLine("$header: ${disguise.hide(it)}") }
                    }
                }
                appendLine()
                append(disguise.hide(readable(answer)))
            },
        )
    }

    /** How a cursor says what it is for. */
    private fun scope(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray())
            .copyOf(6)
            .let(Base64.getUrlEncoder().withoutPadding()::encodeToString)

    private fun checkWhatEveryAnswerHas(answer: Answer) {
        for ((header, value) in ON_EVERY_ANSWER) {
            assertThat(answer.header(header)).describedAs("$header in $answer").isEqualTo(value)
        }
    }

    private fun readable(answer: Answer): String {
        val type = answer.header("Content-Type").orEmpty()
        return when {
            answer.body.isEmpty() -> "(empty)"
            type.startsWith("image/") -> "(${answer.body.size} bytes)"
            type.startsWith("application/x-ndjson") -> answer.text
            else -> ReadableJson.of(answer.text)
        }
    }

    private companion object {

        /**
         * They come from the web server and the connection, and say nothing about the answer. `Vary` only says whether an answer is long
         * enough to be compressed.
         */
        val NOT_COMPARED = setOf("date", "content-length", "transfer-encoding", "connection", "keep-alive", "vary")

        /** Checked each time, but not written in every file. */
        val ON_EVERY_ANSWER = mapOf(
            "content-security-policy" to "default-src 'none'; frame-ancestors 'none'; sandbox",
            "referrer-policy" to "no-referrer",
            "x-content-type-options" to "nosniff",
            "x-frame-options" to "DENY",
            "x-xss-protection" to "0",
        )
    }
}
