package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.card.index.plainText
import dk.frankbille.kortopia.server.card.index.withoutLeadingZeros

private const val LONGEST_SEARCH = 100

/** More words than this say nothing more. */
private const val MOST_WORDS = 8

/** What was typed, made ready to look for in `card_index`. */
class SearchWords(
    typed: String,
) {

    private val all = plainText(typed.take(LONGEST_SEARCH))

    /**
     * Every word must be there: anywhere in a name, as a whole number, or as the beginning of an id with or without its
     * language.
     */
    val words: List<SearchWord> =
        all
            .split(' ')
            .filter { it.isNotEmpty() }
            .take(MOST_WORDS)
            .map {
                SearchWord(
                    namePattern = "%${escapeForLike(it)}%",
                    numberPattern = "% ${escapeForLike(withoutLeadingZeros(it))} %",
                    idPattern = "%\n${escapeForLike(it)}%",
                )
            }

    val isEmpty
        get() = words.isEmpty()

    /** For the names in `card_index`: a card that is called exactly this. */
    val exactNamePattern = "%\n${escapeForLike(all)}\n%"

    fun isFoundIn(texts: List<String?>): Boolean = !isEmpty && texts.any { it != null && all in plainText(it) }

    private fun escapeForLike(text: String): String =
        text
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
}
