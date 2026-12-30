package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.feed.FeedName

private const val ORDINARY_LIMIT = 5000
private const val HIGHEST_LIMIT = 10_000

/** What `/changes/cards` and the others like it are asked. */
data class ChangesQuestion(
    val cursor: String?,
    /** Empty means all. */
    val languages: List<String>,
    val limit: Int,
    /** A cursor is only good for the same. */
    val scope: String,
) {

    companion object {

        /** @param part when the feed has parts that are asked for one at a time: which of them */
        fun of(
            feedName: FeedName,
            cursor: String?,
            languages: List<String>?,
            limit: Int?,
            highestLimit: Int = HIGHEST_LIMIT,
            part: String? = null,
        ): ChangesQuestion {
            val sortedLanguages = sortLanguages(languages)
            val rowsAsked = limit ?: ORDINARY_LIMIT
            if (rowsAsked !in 1..highestLimit) {
                throw InvalidInputException("limit must be from 1 to $highestLimit")
            }
            return ChangesQuestion(
                cursor = cursor,
                languages = sortedLanguages,
                limit = rowsAsked,
                scope = "${listOfNotNull(feedName.id, part).joinToString("/")}:${sortedLanguages.joinToString(",")}",
            )
        }
    }
}
