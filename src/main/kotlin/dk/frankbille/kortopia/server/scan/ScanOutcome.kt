package dk.frankbille.kortopia.server.scan

/** How it went, judged by [JudgementService]. Each scan and each replay has one. */
enum class ScanOutcome {
    /** Answered with the card that it was. */
    RIGHT,

    /** Answered with another card that looks the same: see [SamePictureService]. */
    SAME_PICTURE,

    /** Answered with a card that it wasn't. */
    WRONG,

    /** Asked, whatever the user then said. */
    ASKED,
    GAVE_UP,

    /** Answered, and nobody has said whether that was right. */
    UNKNOWN,
}
