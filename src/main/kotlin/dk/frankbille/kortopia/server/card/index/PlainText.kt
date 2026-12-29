package dk.frankbille.kortopia.server.card.index

import java.text.Normalizer
import java.util.Locale

private val ACCENTS = Regex("[\\u0300-\\u036f]")
private val BLANKS = Regex("[\\s\\p{Z}\\p{Cc}]+")
private val LEADING_ZEROS = Regex("(?<![0-9])0+(?=[0-9])")

/**
 * Text as it is compared: `Pébblit` is `pebblit`, and wide or narrow characters are the ordinary ones. A Japanese か and
 * が stay two.
 */
fun plainText(text: String): String {
    val withoutAccents =
        Normalizer
            .normalize(text, Normalizer.Form.NFKD)
            .replace(ACCENTS, "")
    return Normalizer
        .normalize(withoutAccents, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT)
        .replace(BLANKS, " ")
        .trim()
}

/** `004/102` and `4/102` are the same number. */
fun withoutLeadingZeros(text: String): String = text.replace(LEADING_ZEROS, "")
