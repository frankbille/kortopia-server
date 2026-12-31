package dk.frankbille.kortopia.server.scan

/** What the scanner did with a card that was held in front of it. The codes are in the contract. */
enum class AnswerKind(
    val code: String,
) {
    /** Answered with one card. */
    CARD("card"),

    /** Asked which of some cards it was. */
    ASKED("asked"),
    GAVE_UP("gave-up"),
    ;

    companion object {

        fun find(code: String?): AnswerKind? = entries.firstOrNull { it.code == code }
    }
}
