package dk.frankbille.kortopia.server.web

/** Halves of characters, and what is there without being seen. */
private val UNSEEN = setOf(Character.SURROGATE.toInt(), Character.FORMAT.toInt())
private val KEY = Regex("kp[skb]_[\\w-]*", RegexOption.IGNORE_CASE)
private val EMAIL = Regex("[^\\s@<>()\"',;/]+@[^\\s@<>()\"',;/]+")

/** A program can send very long texts, and looking for emails in one takes long. So not much more is read than is kept. */
private const val READ_FOR_EACH_KEPT = 4L

/**
 * Text from elsewhere, for the lists that administrators read and that are kept: without what a database refuses or
 * what turns text around, and without what looks like one of our keys or an email. A program with a mistake in it can
 * put anything anywhere.
 */
fun safeText(
    text: String,
    longest: Int,
): String {
    val readable = StringBuilder()
    text
        .codePoints()
        .limit(READ_FOR_EACH_KEPT * longest)
        .filter { !Character.isISOControl(it) && Character.getType(it) !in UNSEEN }
        .forEach(readable::appendCodePoint)
    val safe =
        readable
            .replace(KEY, "(a key)")
            .replace(EMAIL, "(an email)")
            .trim()
    return if (safe.codePointCount(0, safe.length) <= longest) {
        safe
    } else {
        safe.substring(0, safe.offsetByCodePoints(0, longest - 1)) + "…"
    }
}
