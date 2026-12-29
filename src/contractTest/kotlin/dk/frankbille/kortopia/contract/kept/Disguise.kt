package dk.frankbille.kortopia.contract.kept

import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64

/**
 * Replaces what is new each time the tests run with what it is, such as `<now>` or `<an id>`. Everything else stays as
 * the server wrote it.
 *
 * The tests use ids and times that this leaves alone: UUIDs that aren't of version 4, and days in 2024.
 */
class Disguise {

    private val names = LinkedHashMap<String, String>()

    fun call(
        value: String,
        name: String,
    ) {
        names[value] = name
    }

    fun hide(text: String): String {
        var hidden = CURSOR.replace(text) { it.groupValues[1] + cursor(it.groupValues[2]) }
        // The longest first, as one can be the beginning of another.
        for ((value, name) in names.entries.sortedByDescending { it.key.length }) {
            hidden = hidden.replace(value, "<$name>")
        }
        return hidden
            .replace(KEY) { "<a new key that begins with ${it.groupValues[1]}>" }
            .replace(RANDOM_ID, "<an id>")
            .replace(WEAK_ETAG, "W/\"<a checksum>\"")
            .replace(TIME) { time(it.value) }
            .replace(DAY) { day(it.value) }
            .replace(UNSEEN) { "<U+%04X>".format(it.value.codePointAt(0)) }
    }

    /**
     * A cursor means nothing to the app, but a later version of the server has to understand it. So what is in it is
     * shown: `<epoch>`, which is random, a checksum of what was asked for, the number of the change, and where in that
     * change.
     */
    private fun cursor(text: String): String {
        val content = runCatching { String(Base64.getUrlDecoder().decode(text)) }.getOrNull() ?: return text
        val parts = content.split('.', limit = 4)
        if (parts.size != 4 || !parts[0].matches(EPOCH)) {
            return text
        }
        return "<epoch>.${parts[1]}.${parts[2]}.${parts[3]}"
    }

    private fun time(text: String): String {
        val fromNow = Duration.ofMillis(text.toLong() - System.currentTimeMillis())
        // To the nearest whole day, from a little earlier than that.
        val days = fromNow.plus(LONGEST_TEST).toDays()
        val isWholeDays = fromNow.minusDays(days).abs() <= LONGEST_TEST
        return when {
            !isWholeDays || days !in 0..MOST_DAYS -> text
            days == 0L -> "<now>"
            else -> "<now + $days days>"
        }
    }

    private fun day(text: String): String {
        if (text == EXAMPLE_DAY) {
            return text
        }
        val today = LocalDate.now(ZoneOffset.UTC)
        val day = runCatching { LocalDate.parse(text) }.getOrNull() ?: return text
        val days = day.toEpochDay() - today.toEpochDay()
        return when {
            days !in -MOST_DAYS..MOST_DAYS -> text
            days == 0L -> "<today>"
            days < 0 -> "<today - ${-days} days>"
            else -> "<today + $days days>"
        }
    }

    private companion object {

        /** In an answer, and in an address. */
        val CURSOR = Regex("""("cursor": "|\bcursor=)([\w-]+)""")
        val EPOCH = Regex("""[0-9a-f]{8}""")
        val KEY = Regex("""\b(kp[skb]_)[\w-]{43}(?![\w-])""")
        val RANDOM_ID = Regex("""\b[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\b""")
        val WEAK_ETAG = Regex("""W/"[0-9a-f]{20}"""")
        val TIME = Regex("""\b[12]\d{12}\b""")

        /** Would look like nothing, or like a new line. */
        val UNSEEN = Regex("""[\p{Zl}\p{Zp}\p{Cf}]""")
        val DAY = Regex("""\b\d{4}-\d{2}-\d{2}\b""")

        const val MOST_DAYS = 400L

        /** The server's texts give it as an example of how a day is written. It is the same on every day. */
        const val EXAMPLE_DAY = "2026-12-28"

        val LONGEST_TEST: Duration = Duration.ofMinutes(10)
    }
}
