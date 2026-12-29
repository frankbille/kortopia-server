package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.exceptions.InvalidInputException

private const val LONGEST_ID = 120
private val LANGUAGE = Regex("[a-z]{2,3}(-[a-z0-9]{2,8})*")
private val ID = Regex("[a-z]{2,3}(-[a-z0-9]{2,8})*/(?!\\.{1,2}$)[^/;\\\\\\s\\p{Z}\\p{Cc}\\p{Cs}]{1,100}")

fun isLanguage(text: String): Boolean = text.length <= LONGEST_ID && LANGUAGE.matches(text)

/** The id of a card or a set, as `CardId` in the contract. It must be possible to ask for it by its address. */
fun isCatalogId(text: String): Boolean = text.length <= LONGEST_ID && ID.matches(text)

/** The id from the two parts of an address, or null when it can't be one. */
fun joinCatalogId(
    language: String,
    part: String,
): String? = "$language/$part".takeIf { isLanguage(language) && isCatalogId(it) }

fun languageOf(catalogId: String): String = catalogId.substringBefore('/')

/** The languages that were asked for, each once and in the same order every time. Empty means all. */
fun sortLanguages(languages: List<String>?): List<String> {
    val sorted =
        languages
            .orEmpty()
            .distinct()
            .sorted()
    if (!sorted.all(::isLanguage)) {
        throw InvalidInputException("A language is such as en, ja or zh-tw")
    }
    return sorted
}
