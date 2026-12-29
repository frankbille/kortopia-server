package dk.frankbille.kortopia.server.portfolio.copy

/**
 * How worn a copy is, the best first, in Cardmarket's steps. A copy whose condition isn't set has none of them: null here,
 * and empty text in the API and the database.
 *
 * The codes are in the API, in the database and on phones, so they can't be changed. How to add a step is in
 * docs/ARCHITECTURE.md.
 */
enum class CardCondition(
    val code: String,
) {
    MINT("mint"),
    NEAR_MINT("near-mint"),
    EXCELLENT("excellent"),
    GOOD("good"),
    LIGHT_PLAYED("light-played"),
    PLAYED("played"),
    POOR("poor"),
    ;

    companion object {

        fun find(code: String): CardCondition? = entries.firstOrNull { it.code == code }
    }
}

/** As the API and the database have it. */
fun CardCondition?.toText(): String = this?.code ?: ""
