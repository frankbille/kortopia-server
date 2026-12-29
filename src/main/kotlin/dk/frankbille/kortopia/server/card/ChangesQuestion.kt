package dk.frankbille.kortopia.server.card

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.feed.FeedName

private const val ORDINARY_LIMIT = 5000
private const val HIGHEST_LIMIT = 10_000

/** What `/changes/cards` and `/changes/prices` are asked. */
data class ChangesQuestion(
    val cursor: String?,
    /** Empty means all. */
    val languages: List<String>,
    val limit: Int,
    /** A cursor is only good for the same. */
    val scope: String,
) {

    companion object {

        fun of(
            feedName: FeedName,
            cursor: String?,
            languages: List<String>?,
            limit: Int?,
        ): ChangesQuestion {
            val sortedLanguages = sortLanguages(languages)
            val rowsAsked = limit ?: ORDINARY_LIMIT
            if (rowsAsked !in 1..HIGHEST_LIMIT) {
                throw InvalidInputException("limit must be from 1 to 10000")
            }
            return ChangesQuestion(
                cursor = cursor,
                languages = sortedLanguages,
                limit = rowsAsked,
                scope = "${feedName.id}:${sortedLanguages.joinToString(",")}",
            )
        }
    }
}
