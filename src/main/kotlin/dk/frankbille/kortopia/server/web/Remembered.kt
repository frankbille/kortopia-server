package dk.frankbille.kortopia.server.web

/**
 * Text from elsewhere, for the lists that administrators read and that are kept: at most [max] characters, without what a database refuses or what turns text
 * around, and without what looks like one of our keys or an email. A program with a mistake in it can put anything anywhere.
 */
fun remembered(text: String, max: Int): String {
    val plain = StringBuilder()
    // Not much more than is kept: a program can send very long texts, and looking for emails in one takes long.
    text.codePoints().limit(4L * max).filter { !Character.isISOControl(it) && Character.getType(it) !in UNSEEN }.forEach(plain::appendCodePoint)
    val safe = plain.replace(KEY, "(a key)").replace(EMAIL, "(an email)").trim()
    return if (safe.codePointCount(0, safe.length) <= max) safe else safe.substring(0, safe.offsetByCodePoints(0, max - 1)) + "…"
}

/** Halves of characters, and what is there without being seen. */
private val UNSEEN = setOf(Character.SURROGATE.toInt(), Character.FORMAT.toInt())
private val KEY = Regex("kp[skb]_[\\w-]*", RegexOption.IGNORE_CASE)
private val EMAIL = Regex("[^\\s@<>()\"',;/]+@[^\\s@<>()\"',;/]+")
