package dk.frankbille.kortopia.server.backoffice.card

/** The patterns for `LIKE` that one word is looked for with in `card_index`, with `\` as the escape character. */
data class SearchWord(
    val namePattern: String,
    val numberPattern: String,
    val idPattern: String,
)
