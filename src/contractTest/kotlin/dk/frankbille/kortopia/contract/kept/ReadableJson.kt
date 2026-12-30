package dk.frankbille.kortopia.contract.kept

/**
 * Puts line breaks in JSON, so that a person can read and compare it. It never reads a value: numbers, texts and the
 * order of fields are shown exactly as the server wrote them, so `1.0` isn't the same as `1`.
 */
object ReadableJson {

    /** A text is matched without going back, which for a long one, such as a fingerprint, would fill the stack. */
    private val PART = Regex(""""(?:[^"\\]++|\\.)*+"|[{}\[\],:]|[^\s"{}\[\],:]+|\s+""")

    fun of(json: String): String {
        val result = StringBuilder()
        var depth = 0
        var before = ""
        for (part in PART.findAll(json).map { it.value }) {
            // White space between the parts would be a change too, so it is shown.
            val shown = if (part.isBlank()) "<white space>" else part
            val closes = part == "}" || part == "]"
            if (closes) {
                depth--
            }
            val isEmpty = closes && (before == "{" || before == "[")
            val beginsLine = closes || before == "{" || before == "[" || before == ","
            if (beginsLine && !isEmpty) {
                result.append('\n').append("  ".repeat(depth))
            }
            if (before == ":") {
                result.append(' ')
            }
            result.append(shown)
            if (part == "{" || part == "[") {
                depth++
            }
            before = part
        }
        return result.toString()
    }
}
