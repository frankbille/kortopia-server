package dk.frankbille.kortopia.server.backoffice.missing

/** Which of the cards that lack something. The keys are in the address. */
enum class Selection(
    val key: String?,
    val title: String,
) {
    /** Those one wouldn't expect: other cards in the set have it, or the card itself had it before. */
    STANDS_OUT(null, "Stands out"),

    /** Sets where no card has it. */
    WHOLE_SETS("sets", "Whole sets"),
    ALL("all", "All cards"),
}
