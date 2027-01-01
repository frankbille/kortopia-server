package dk.frankbille.kortopia.contract.kept

import dk.frankbille.kortopia.contract.http.Answer
import org.assertj.core.api.Assertions.assertThat

/**
 * Compares answers with the kept ones: the status, the headers, and the body with every field, value and order.
 *
 * What is new each time is hidden by [Disguise]. Each test class has one of these, so that a name it gives to something
 * is only its own.
 *
 * @param onEveryAnswer the headers that are checked each time instead of being written. The backoffice has
 * [ON_EVERY_PAGE]
 */
class KeptAnswers(
    private val onEveryAnswer: Map<String, String> = ON_EVERY_API_ANSWER,
) {

    private val disguise = Disguise()

    /**
     * From now on, [value] is shown as `<name>`. For what is random, but has to be the same thing wherever it comes.
     */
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
        disguise.call(scope("graded values $id"), "$name's graded values")
        disguise.call(scope("graded prices $id"), "$name's graded prices")
    }

    /**
     * @param name the path under `kept/answers`, as [KeptFile] says
     * @param hasSecurityHeaders false for the few answers that are given before the server adds them
     */
    fun compare(
        name: String,
        answer: Answer,
        hasSecurityHeaders: Boolean = true,
    ) {
        compare(name, answer, readable(answer), if (hasSecurityHeaders) onEveryAnswer else emptyMap())
    }

    /** The same, but for a page: how it looks isn't held still, so what is in it isn't written. */
    fun compareHeaders(
        name: String,
        answer: Answer,
    ) {
        compare(name, answer, "(not kept)", onEveryAnswer)
    }

    /** @param known headers that have to be there, and aren't written */
    private fun compare(
        name: String,
        answer: Answer,
        body: String,
        known: Map<String, String>,
    ) {
        for ((header, value) in known) {
            assertThat(answer.header(header)).describedAs("$header in $answer").isEqualTo(value)
        }
        KeptFile("answers/$name").compare(
            buildString {
                appendLine(disguise.hide(answer.request))
                appendLine()
                appendLine(answer.status)
                for ((header, values) in answer.headers.toSortedMap()) {
                    if (header !in NOT_COMPARED && header !in known) {
                        values.forEach { appendLine("$header: ${disguise.hide(it)}") }
                    }
                }
                appendLine()
                append(disguise.hide(body))
            },
        )
    }

    /** How a cursor says what it is for. */
    private fun scope(text: String): String =
        // 8 characters are 6 bytes.
        Checksum.of(text).take(8)

    private fun readable(answer: Answer): String {
        val type = answer.header("Content-Type").orEmpty()
        return when {
            answer.body.isEmpty() -> "(empty)"
            type.startsWith("image/") -> "(${answer.body.size} bytes)"
            type.startsWith("application/x-ndjson") -> answer.text
            else -> withoutGradingCompanies(ReadableJson.of(answer.text))
        }
    }

    /**
     * Every answer to a sync has the same long list of companies and grades. It is compared with a file of its own, and
     * the answer only says so.
     */
    private fun withoutGradingCompanies(json: String): String {
        val list = GRADING_COMPANIES.find(json) ?: return json
        KeptFile("grading-companies").compare(list.value.trim())
        return json.replaceRange(list.range, "\n  \"gradingCompanies\": (as in grading-companies.txt)")
    }

    companion object {

        /** From the name to the bracket that ends it, which is as far to the left. */
        private val GRADING_COMPANIES = Regex("""\n  "gradingCompanies": \[.*?\n  ]""", RegexOption.DOT_MATCHES_ALL)

        /**
         * They come from the web server and the connection, and say nothing about the answer. `Vary` only says whether
         * an answer is long enough to be compressed.
         */
        private val NOT_COMPARED =
            setOf("date", "content-length", "transfer-encoding", "connection", "keep-alive", "vary")

        /** Checked each time, but not written in every file. */
        val ON_EVERY_API_ANSWER = mapOf(
            "content-security-policy" to "default-src 'none'; frame-ancestors 'none'; sandbox",
            "referrer-policy" to "no-referrer",
            "x-content-type-options" to "nosniff",
            "x-frame-options" to "DENY",
            "x-xss-protection" to "0",
        )

        /** The same for what is under `/backoffice`, which may use its own style, pictures and forms. */
        val ON_EVERY_PAGE = ON_EVERY_API_ANSWER + (
            "content-security-policy" to
                "default-src 'none'; style-src 'self'; img-src 'self'; form-action 'self'; " +
                "base-uri 'none'; frame-ancestors 'none'"
            )
    }
}
