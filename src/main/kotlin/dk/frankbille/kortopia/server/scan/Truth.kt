package dk.frankbille.kortopia.server.scan

/** What is known about a scan. Only what somebody did says anything: a scan that nobody said anything about isn't right. */
enum class Truth {
    /** Also when what was said is taken back. */
    UNKNOWN,

    /** A card was added from it, so that is probably the right one. */
    CONFIRMED,

    /** The answer was wrong, and the user found the right card. */
    CORRECTED,

    /** The answer was wrong, and nobody said which card it was. */
    WRONG,
    ;

    val code: String = name.lowercase()

    val hasRightCard: Boolean
        get() = this == CONFIRMED || this == CORRECTED

    companion object {

        fun find(code: String?): Truth? = entries.firstOrNull { it.code == code }
    }
}
