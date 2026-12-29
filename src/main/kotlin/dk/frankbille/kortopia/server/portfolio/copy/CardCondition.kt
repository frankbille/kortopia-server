package dk.frankbille.kortopia.server.portfolio.copy

/**
 * How worn a copy is, the best first, in Cardmarket's steps. A copy whose condition isn't set has none of them: null here,
 * and empty text in the API and the database.
 *
 * The codes are in the API, in the database and on phones, so they can't be changed. How to add a step, or change a
 * share, is in docs/ARCHITECTURE.md. Where the shares come from is in docs/DECISIONS.md.
 *
 * @property share how much of the usual price such a copy is worth, in percent
 */
enum class CardCondition(
    val code: String,
    val share: Int,
) {
    MINT("mint", 100),
    NEAR_MINT("near-mint", 100),
    EXCELLENT("excellent", 90),
    GOOD("good", 75),
    LIGHT_PLAYED("light-played", 55),
    PLAYED("played", 40),
    POOR("poor", 30),
    ;

    companion object {

        fun find(code: String): CardCondition? = entries.firstOrNull { it.code == code }
    }
}

/** As the API and the database have it. */
fun CardCondition?.toText(): String = this?.code ?: ""
